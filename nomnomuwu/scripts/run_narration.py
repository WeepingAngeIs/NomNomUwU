#!/usr/bin/env python3
"""Record real Minecraft/flite output on a private runner-only PulseAudio sink."""
import array
import hashlib
import json
import math
import os
from pathlib import Path
import re
import signal
import socket
import struct
import subprocess
import time
import wave
from narration_inputs import DEST, JAR, SHA, REPO, verify

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'
AUDIO = RUN / 'audio'
PROCESSES, LOGS = [], []


def require(condition, code):
    if not condition:
        raise RuntimeError(code)


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix('.tmp')
    temporary.write_text(json.dumps(value, indent=2) + '\n'); temporary.replace(path)


def read(path):
    return json.loads(path.read_text()) if path.is_file() else None


def env(display=None):
    keys = ('PATH', 'HOME', 'JAVA_HOME', 'NOMNOM_JAVA_HOME', 'LANG', 'LC_ALL', 'TZ',
            'GITHUB_SHA', 'GITHUB_RUN_ID', 'GITHUB_RUN_ATTEMPT', 'GITHUB_REPOSITORY', 'GITHUB_ACTIONS')
    result = {key: os.environ[key] for key in keys if key in os.environ}
    result.update(LIBGL_ALWAYS_SOFTWARE='true', ALSOFT_DRIVERS='null', LP_NUM_THREADS='2', MESA_GLTHREAD='false',
                  PULSE_SERVER='unix:' + str(RUN / 'pulse.sock'), PULSE_SINK='nomnom_narration',
                  XDG_RUNTIME_DIR=str(RUN / 'runtime'), ALSA_CONFIG_PATH=str(RUN / 'asound.conf'))
    if display: result['DISPLAY'] = display
    return result


def start(role, argv, display=None):
    log = (RUN / (role + '.log')).open('wb'); LOGS.append(log)
    process = subprocess.Popen(argv, cwd=ROOT, env=env(display), stdin=subprocess.DEVNULL,
                               stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    PROCESSES.append((role, process)); return process


def stop(process):
    if process.poll() is None:
        os.killpg(process.pid, signal.SIGINT)
        try: process.wait(timeout=8)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGTERM)
            try: process.wait(timeout=4)
            except subprocess.TimeoutExpired: os.killpg(process.pid, signal.SIGKILL)


def healthy():
    for role in ('server', 'client'):
        result = read(SHARED / (role + '-result.json'))
        if result and result.get('status') == 'failed':
            raise RuntimeError(result.get('failure_code', 'NARRATION_FIXTURE_FAILED'))
    for role, process in PROCESSES:
        if role in ('server', 'client', 'pulse', 'xvfb') and process.poll() is not None:
            raise RuntimeError(role.upper() + '_EXITED_EARLY')


def wait_file(name, timeout=120, predicate=lambda value: True):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        healthy(); value = read(SHARED / name)
        if value is not None and predicate(value): return value
        time.sleep(0.2)
    raise RuntimeError('WAIT_' + name.replace('.json', '').replace('-', '_').upper() + '_TIMEOUT')


def wav_pcm(path):
    if not path.is_file(): return b''
    data = path.read_bytes()
    if len(data) < 12 or data[:4] != b'RIFF' or data[8:12] != b'WAVE': return b''
    offset = 12
    while offset + 8 <= len(data):
        kind = data[offset:offset + 4]; size = struct.unpack_from('<I', data, offset + 4)[0]
        if kind == b'data': return data[offset + 8:len(data) - ((len(data) - offset - 8) % 2)]
        offset += 8 + size + (size % 2)
    return b''


def amplitudes(pcm):
    samples = array.array('h'); samples.frombytes(pcm)
    if not samples: return 0.0, 0.0
    return math.sqrt(sum(value * value for value in samples) / len(samples)) / 32768, max(abs(v) for v in samples) / 32768


def audio_stats(path):
    with wave.open(str(path), 'rb') as audio:
        require(audio.getnchannels() == 1 and audio.getsampwidth() == 2 and audio.getframerate() == 24000,
                'UNEXPECTED_AUDIO_CAPTURE_FORMAT')
        pcm = audio.readframes(audio.getnframes()); seconds = audio.getnframes() / 24000
    rms, peak = amplitudes(pcm)
    active = sum(amplitudes(pcm[n:n + 960])[0] > 0.001 for n in range(0, len(pcm), 960)) * 0.02
    return {'file': path.name, 'bytes': path.stat().st_size, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
            'sample_rate': 24000, 'channels': 1, 'sample_width': 2, 'duration_seconds': seconds,
            'rms': rms, 'peak': peak, 'active_seconds': active,
            'capture': 'Original isolated PulseAudio sink-monitor WAV; no editing, speech replacement or microphone input',
            'original_unmodified': True}


def recorder(name):
    return start('record-' + name, ['parec', '--file-format=wav', '--format=s16le', '--rate=24000', '--channels=1',
                                   '--latency-msec=20', '--device=nomnom_narration.monitor', str(AUDIO / (name + '.wav'))])


def command(number, action):
    write(SHARED / 'command.json', {'id': number, 'action': action})


def segment(number, action):
    path = AUDIO / (action + '.wav'); recording = recorder(action)
    try:
        # parec/libsndfile may not flush its first PCM block within one second.
        # Wait for measured pre-roll, keeping missing audio distinct from noise.
        pre_roll_deadline = time.monotonic() + 15
        while True:
            healthy(); require(recording.poll() is None, 'AUDIO_RECORDER_EXITED_EARLY')
            before = wav_pcm(path)
            if len(before) >= 24000: break
            require(time.monotonic() < pre_roll_deadline, 'AUDIO_RECORDER_PREROLL_TIMEOUT')
            time.sleep(0.1)
        silence_rms, _ = amplitudes(before)
        require(silence_rms < 0.0002, 'PRE_NARRATION_AUDIO_NOT_SILENT')
        requested = time.time(); command(number, action)
        started = time.monotonic(); last_active = started; offset = len(before); heard = False; active_chunks = 0
        while time.monotonic() - started < 100:
            healthy(); require(recording.poll() is None, 'AUDIO_RECORDER_EXITED_EARLY')
            pcm = wav_pcm(path); new = pcm[offset:]; offset = len(pcm)
            if len(new) >= 480 and amplitudes(new)[0] > 0.001:
                last_active = time.monotonic(); heard = True; active_chunks += 1
            ack = read(SHARED / 'ack.json')
            utterances = (read(SHARED / 'utterances.json') or {}).get('utterances', [])
            spoken = [u for u in utterances if u.get('segment') == action and u.get('forwardedToNative')]
            if heard and active_chunks >= 5 and ack and ack.get('id') == number and spoken \
                    and time.monotonic() - last_active > 3 and time.monotonic() - started > 6:
                break
            time.sleep(0.2)
        else: raise RuntimeError('AUDIBLE_' + action.upper() + '_TIMEOUT')
    finally: stop(recording)
    result = audio_stats(path)
    require(result['active_seconds'] >= 1 and result['rms'] > 0.001 and result['peak'] > 0.01,
            'AUDIBLE_SPEECH_SIGNAL_MISSING')
    result.update(status='passed', segment=action, command_id=number, request_epoch_seconds=requested,
                  preceding_silence_rms=silence_rms, native_utterances=len(spoken), ui_ack=ack)
    write(SHARED / ('audio-' + action + '.json'), result)
    print('NOMNOM_NARRATION_AUDIO_PASS ' + action, flush=True)
    return result


def native_packages(client):
    packages = ['libflite1', 'flite1-dev', 'libasound2-plugins', 'pulseaudio', 'pulseaudio-utils']
    installed = subprocess.check_output(['dpkg-query', '-W', '-f=${Package}\t${Version}\t${Architecture}\n', *packages], text=True)
    libraries = []
    mapped = set()
    for line in Path(f'/proc/{client.pid}/maps').read_text().splitlines():
        fields = line.split()
        if len(fields) >= 6 and '/libflite' in fields[-1] and fields[-1].endswith(('.so', '.so.1', '.so.2', '.so.2.2')):
            mapped.add(Path(fields[-1]).resolve())
    # A launch shell can be the parent of Java; inspect its descendant processes as well.
    children = subprocess.check_output(['ps', '-eo', 'pid,ppid,comm'], text=True).splitlines()[1:]
    records = [line.split(None, 2) for line in children if len(line.split(None, 2)) == 3]
    descendants = {client.pid}
    for _ in range(6):
        descendants |= {int(pid) for pid, parent, _ in records if int(parent) in descendants}
    for pid in descendants:
        maps = Path(f'/proc/{pid}/maps')
        if not maps.is_file(): continue
        for line in maps.read_text().splitlines():
            fields = line.split()
            if len(fields) >= 6 and '/libflite' in fields[-1] and Path(fields[-1]).is_file():
                mapped.add(Path(fields[-1]).resolve())
    require(any(p.name.startswith('libflite.so') for p in mapped), 'CLIENT_LOADED_FLITE_LIBRARY_NOT_OBSERVED')
    for path in sorted(mapped):
        libraries.append({'file': path.name, 'bytes': path.stat().st_size, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()})
    return {'packages': [dict(zip(('package', 'version', 'architecture'), line.split('\t'))) for line in installed.splitlines()],
            'loaded_flite_libraries': libraries, 'runner_image': os.environ.get('ImageOS', 'ubuntu24'),
            'runner_image_version': os.environ.get('ImageVersion', 'unreported'),
            'audio_route': 'Minecraft native flite -> ALSA pulse plugin -> private PulseAudio null sink -> monitor WAV',
            'game_audio': 'OpenAL null backend; only native narration enters the capture sink', 'microphone_used': False}


def diagnostics():
    result = {}
    for role in ('server', 'client', 'pulse'):
        path = RUN / (role + '.log'); lines = []
        if path.is_file():
            for line in path.read_text(errors='replace').splitlines():
                if not re.search(r'(?:Exception|Error):|NOMNOM_NARRATION_FAILURE|ALSA lib|flite|Failed to|SIGABRT|SIGSEGV', line): continue
                if any(word in line.lower() for word in ('token', 'secret', 'authorization', 'password', 'session')): continue
                line = re.sub(r'(?:/[A-Za-z0-9_.,@+%:=~-]+){2,}', '<runner-path>', line)
                line = re.sub(r'\b[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\b', '<fixture-id>', line)
                lines.append(line[:500])
                if len(lines) == 40: break
        result[role] = lines
    write(SHARED / 'selected-diagnostics.json', result)


def main():
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO,
            'AUTHORIZED_HOSTED_REPOSITORY_REQUIRED')
    verify()
    require(not (RUN / 'server/narration-fixture-world').exists()
            and not (SHARED / 'supervisor-result.json').exists(), 'FRESH_DISPOSABLE_NARRATION_DIRECTORY_REQUIRED')
    for directory in (SHARED, AUDIO, RUN / 'server', RUN / 'client', RUN / 'runtime'):
        directory.mkdir(parents=True, exist_ok=True)
    RUN.chmod(0o700); (RUN / 'runtime').chmod(0o700)
    (RUN / 'pulse.pa').write_text('load-module module-native-protocol-unix socket=' + str(RUN / 'pulse.sock') + ' auth-anonymous=1\n'
                                 'load-module module-null-sink sink_name=nomnom_narration rate=24000 channels=1\n'
                                 'set-default-sink nomnom_narration\nset-default-source nomnom_narration.monitor\n')
    (RUN / 'asound.conf').write_text('pcm.!default { type pulse }\nctl.!default { type pulse }\n')
    (RUN / 'server/eula.txt').write_text('eula=true\n')
    (RUN / 'server/server.properties').write_text(
        'server-ip=127.0.0.1\nserver-port=25565\nonline-mode=false\nenforce-secure-profile=false\n'
        'level-name=narration-fixture-world\nlevel-type=minecraft:flat\nlevel-seed=12345\n'
        'generate-structures=false\nmax-players=1\nview-distance=3\nsimulation-distance=3\n'
        'spawn-protection=0\ngamemode=survival\ndifficulty=normal\npvp=false\nenable-query=false\nenable-rcon=false\n')
    (RUN / 'client/options.txt').write_text(
        'autoJump:false\nenableVsync:false\nmaxFps:30\nrenderDistance:4\nsimulationDistance:4\n'
        'guiScale:2\npauseOnLostFocus:false\nonboardAccessibility:false\ntutorialStep:none\n'
        'narrator:1\nfullscreen:false\nsoundCategory_master:1.0\nsoundCategory_music:0.0\nlang:en_us\nskipMultiplayerWarning:true\n')
    outcome = {'status': 'failed', 'scope': 'new audible narration only; one real client on a disposable dedicated server',
               'production_rebuilt': False, 'tested_jar_sha256': SHA, 'two_client_checks_reused': True,
               'emi_installed': False, 'audio': []}
    try:
        start('pulse', ['pulseaudio', '-n', '--daemonize=no', '--exit-idle-time=-1', '--use-pid-file=false',
                        '--disable-shm=true', '--file=' + str(RUN / 'pulse.pa')])
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            if subprocess.run(['pactl', 'info'], env=env(), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0: break
            time.sleep(0.3)
        else: raise RuntimeError('PRIVATE_AUDIO_SINK_START_FAILED')
        launches = read(ROOT / 'build/narration-launches.json')
        start('server', ['bash', launches['server']]); wait_file('server-ready.json', 180)
        start('xvfb', ['Xvfb', ':93', '-screen', '0', '1280x800x24', '-nolisten', 'tcp']); time.sleep(2)
        client = start('client', ['bash', launches['client']], ':93'); wait_file('client-ready.json', 180)
        write(SHARED / 'audio-runtime.json', native_packages(client))
        command(1, 'eat'); wait_file('ack.json', 40, lambda v: v.get('id') == 1)
        time.sleep(6)
        baseline = recorder('silence-control'); time.sleep(3); stop(baseline)
        control = audio_stats(AUDIO / 'silence-control.wav')
        require(control['rms'] < 0.0002 and control['peak'] < 0.005, 'SILENCE_CONTROL_FAILED')
        control['status'] = 'passed'; outcome['silence_control'] = control
        for number, action in enumerate(('journal', 'cookbook', 'recipe', 'controls'), 2):
            outcome['audio'].append(segment(number, action))
        command(6, 'finish'); wait_file('client-result.json', 30); wait_file('server-result.json', 30)
        verify(); outcome['production_bytes_unchanged_after_run'] = True; outcome['status'] = 'passed'
    except Exception as failure:
        code = str(failure); outcome['failure_code'] = code if re.fullmatch(r'[A-Z0-9_]{1,100}', code) else 'NARRATION_SUPERVISOR_FAILURE'
        print('NOMNOM_NARRATION_FAILURE ' + outcome['failure_code'], flush=True)
    finally:
        for _, process in reversed(PROCESSES): stop(process)
        for log in LOGS: log.close()
        diagnostics(); write(SHARED / 'supervisor-result.json', outcome)
    print('NOMNOM_NARRATION_SUPERVISOR ' + outcome['status'], flush=True)
    if outcome['status'] != 'passed': raise SystemExit(1)


if __name__ == '__main__': main()
