#!/usr/bin/env python3
"""Continuously capture native speech across real Escape/Done closes and reopen."""
import json
import os
from pathlib import Path
import subprocess
import threading
import time
import wave
import run_narration as base
from interruption_inputs import verify
from narration_inputs import SHA, REPO
if os.environ.get('NOM_NARRATION_CLOSE_FIX') == 'true':
    from narration_close_candidate import verify

ROOT, RUN, SHARED, AUDIO = base.ROOT, base.RUN, base.SHARED, base.AUDIO
require, read, write = base.require, base.read, base.write


class ContinuousCapture:
    """First capture of raw monitor samples, wrapped once as a lossless PCM WAV."""
    def __init__(self):
        self.path = AUDIO / 'cookbook-close-reopen.wav'
        self.frames, self.sample_count, self.error = [], 0, None
        self.lock = threading.Lock()
        self.writer = wave.open(str(self.path), 'wb')
        self.writer.setnchannels(1); self.writer.setsampwidth(2); self.writer.setframerate(24000)
        log = (RUN / 'continuous-recorder.log').open('wb'); base.LOGS.append(log)
        self.process = subprocess.Popen(['parec', '--raw', '--format=s16le', '--rate=24000', '--channels=1',
                                         '--latency-msec=20', '--device=nomnom_narration.monitor'],
                                        cwd=ROOT, env=base.env(), stdout=subprocess.PIPE, stderr=log,
                                        stdin=subprocess.DEVNULL, start_new_session=True)
        base.PROCESSES.append(('continuous-recorder', self.process))
        self.thread = threading.Thread(target=self.consume, daemon=True); self.thread.start()
        self.closed = False

    def consume(self):
        pending = b''
        try:
            while True:
                chunk = os.read(self.process.stdout.fileno(), 960)
                if not chunk: break
                pending += chunk
                while len(pending) >= 960:
                    self.append(pending[:960]); pending = pending[960:]
            if pending:
                require(len(pending) % 2 == 0, 'INCOMPLETE_PCM_SAMPLE')
                self.append(pending)
        except Exception:
            self.error = 'CONTINUOUS_CAPTURE_READER_FAILED'

    def append(self, pcm):
        arrived = time.time(); rms, peak = base.amplitudes(pcm)
        self.writer.writeframesraw(pcm)
        with self.lock:
            self.frames.append({'arrival_epoch_seconds': arrived, 'first_sample': self.sample_count,
                                'samples': len(pcm) // 2, 'rms': rms, 'peak': peak})
            self.sample_count += len(pcm) // 2

    def snapshot(self):
        require(self.error is None, self.error or 'CONTINUOUS_CAPTURE_READER_FAILED')
        require(self.process.poll() is None, 'CONTINUOUS_RECORDER_EXITED_EARLY')
        with self.lock: return list(self.frames)

    def close(self):
        if self.closed: return
        base.stop(self.process); self.thread.join(timeout=5)
        require(not self.thread.is_alive(), 'CAPTURE_THREAD_DID_NOT_FINISH')
        self.writer.close(); self.closed = True
        write(SHARED / 'audio-frame-timeline.json', {
            'sample_rate': 24000, 'channels': 1, 'sample_width': 2, 'samples': self.sample_count,
            'frame_seconds': 0.02, 'clock': 'runner epoch at receipt of each unchanged PCM frame',
            'frames': self.frames})


def events():
    return (read(SHARED / 'native-events.json') or {}).get('events', [])


def until(predicate, code, timeout=20):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        base.healthy()
        result = predicate()
        if result: return result
        time.sleep(0.02)
    raise RuntimeError(code)


def input_command(number, action):
    base.command(number, action)
    return base.wait_file('ack.json', 30, lambda value: value.get('id') == number)


def active_speech(capture, phase, required_term):
    def check():
        spoken = [e for e in events() if e.get('phase') == phase and e.get('method') == 'say'
                  and e.get('forwardedToNative') and required_term in e.get('text', '')]
        if not spoken: return None
        event = spoken[-1]; called = event['calledAtEpochMs'] / 1000
        frames = [f for f in capture.snapshot() if f['arrival_epoch_seconds'] >= called]
        active = [f for f in frames if f['rms'] > 0.001 and f['peak'] > 0.01]
        if time.time() - called >= 1.2 and len(active) >= 25 and any(f['rms'] > 0.001 for f in frames[-5:]):
            require(event.get('interrupt') is True, 'NORMAL_UI_SPEECH_MUST_INTERRUPT_OLD_QUEUE')
            return {'native_call': event, 'active_frames_before_close': len(active),
                    'last_active_epoch_seconds': active[-1]['arrival_epoch_seconds']}
        return None
    return until(check, 'EXPECTED_ACTIVE_NATIVE_SPEECH_MISSING', 20)


def close_and_measure(capture, number, action):
    ack = input_command(number, action)
    write(SHARED / (action + '-input.json'), ack)
    facts = ack['facts']; closed_at = facts['closeKeyEpochMs'] / 1000
    require(facts['screen'] == 'world' and facts['networkConnected'], 'CLOSE_ACK_NOT_CONNECTED_WORLD')
    until(lambda: capture.snapshot()[-1]['arrival_epoch_seconds'] >= closed_at + 4.5,
          'POST_CLOSE_CAPTURE_TIMEOUT', 10)
    frames = capture.snapshot()
    before = [f for f in frames if closed_at - 0.6 <= f['arrival_epoch_seconds'] <= closed_at]
    require(any(f['rms'] > 0.001 and f['peak'] > 0.01 for f in before), 'CLOSE_WAS_NOT_DURING_AUDIBLE_SPEECH')
    after = [f for f in frames if closed_at + 1 <= f['arrival_epoch_seconds'] <= closed_at + 4.5]
    quiet_seconds = sum(f['samples'] for f in after) / 24000
    require(quiet_seconds >= 3, 'POST_CLOSE_QUIET_WINDOW_TOO_SHORT')
    require(all(f['rms'] < 0.0002 and f['peak'] < 0.005 for f in after), 'SPEECH_CONTINUED_AFTER_SCREEN_CLOSE')
    native = events()
    clears = [e for e in native if e.get('phase') == action and e.get('method') == 'clear'
              and e.get('forwardedToNative') and closed_at - 0.01 <= e['calledAtEpochMs'] / 1000
              <= facts['closeReturnedEpochMs'] / 1000 + 0.1]
    require(clears, 'NORMAL_SCREEN_CLOSE_DID_NOT_CLEAR_NATIVE_QUEUE')
    require(not any(e.get('method') == 'say' and closed_at + 0.2 <= e['calledAtEpochMs'] / 1000 <= closed_at + 4.5
                    for e in native), 'QUEUED_SPEECH_RESTARTED_WHILE_SCREEN_CLOSED')
    active = [f for f in frames if closed_at - 0.6 <= f['arrival_epoch_seconds'] <= closed_at + 4.5 and f['rms'] > 0.001]
    last_active = max(f['arrival_epoch_seconds'] for f in active)
    latency = max(0, last_active - closed_at) + 0.02
    require(latency <= 1.02, 'NATIVE_CLOSE_STOP_LATENCY_TOO_LONG')
    result = {'status': 'passed', 'action': action, 'entry_point': facts['entryPoint'],
              'close_epoch_seconds': closed_at, 'closed_while_audible': True,
              'observed_stop_latency_upper_bound_seconds': latency, 'allowed_settle_seconds': 1.0,
              'quiet_window_start_epoch_seconds': closed_at + 1,
              'quiet_window_end_epoch_seconds': closed_at + 4.5,
              'quiet_pcm_seconds': quiet_seconds, 'quiet_max_rms': max(f['rms'] for f in after),
              'quiet_max_peak': max(f['peak'] for f in after), 'native_clear_calls': clears,
              'queued_speech_while_closed': 0, 'ui_ack': ack}
    write(SHARED / (action + '-result.json'), result)
    print('NOMNOM_INTERRUPTION_PASS ' + action, flush=True)
    return result


def prepare():
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_NARRATION_INTERRUPT') == 'true', 'AUTHORIZED_HOSTED_INTERRUPTION_REQUIRED')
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


def main():
    prepare(); capture = None
    identity = read(base.DEST / 'input-provenance.json')
    outcome = {'status': 'failed', 'scope': 'Native Escape/Done screen-close interruption and reopen in one real connected client',
               'production_rebuilt': identity['rebuilt'], 'tested_jar_sha256': identity['production_jar']['sha256'], 'prior_passing_checks_rerun': False,
               'emi_installed': False, 'close_results': [], 'audio_edited': False,
               'fixture_invoked_native_stop_or_mute': False}
    try:
        base.start('pulse', ['pulseaudio', '-n', '--daemonize=no', '--exit-idle-time=-1', '--use-pid-file=false',
                            '--disable-shm=true', '--file=' + str(RUN / 'pulse.pa')])
        until(lambda: subprocess.run(['pactl', 'info'], env=base.env(), stdout=subprocess.DEVNULL,
                                     stderr=subprocess.DEVNULL).returncode == 0, 'PRIVATE_AUDIO_SINK_START_FAILED')
        launches = read(ROOT / 'build/narration-launches.json')
        base.start('server', ['bash', launches['server']]); base.wait_file('server-ready.json', 180)
        base.start('xvfb', ['Xvfb', ':93', '-screen', '0', '1280x800x24', '-nolisten', 'tcp']); time.sleep(2)
        client = base.start('client', ['bash', launches['client']], ':93'); base.wait_file('client-ready.json', 180)
        write(SHARED / 'audio-runtime.json', base.native_packages(client))
        input_command(1, 'eat'); time.sleep(6)
        capture = ContinuousCapture()
        until(lambda: len(capture.snapshot()) >= 100, 'AUDIO_PREROLL_TIMEOUT', 15)
        baseline = capture.snapshot()[:100]
        require(all(f['rms'] < 0.0002 and f['peak'] < 0.005 for f in baseline), 'SILENT_BASELINE_FAILED')
        outcome['silence_control'] = {'status': 'passed', 'pcm_seconds': 2.0, 'first_sample': 0,
                                      'samples': 48000, 'max_rms': max(f['rms'] for f in baseline),
                                      'max_peak': max(f['peak'] for f in baseline)}
        input_command(2, 'open-cookbook')
        outcome['initial_speech'] = active_speech(capture, 'open-cookbook', 'Cookbook')
        outcome['close_results'].append(close_and_measure(capture, 3, 'close-escape'))
        reopened_at = time.time(); input_command(4, 'reopen')
        outcome['reopened_speech'] = active_speech(capture, 'reopen', 'Tried')
        require(reopened_at > outcome['close_results'][0]['quiet_window_end_epoch_seconds'], 'REOPEN_BEFORE_PROVEN_SILENCE')
        outcome['reopen_epoch_seconds'] = reopened_at
        outcome['close_results'].append(close_and_measure(capture, 5, 'close-done'))
        base.command(6, 'finish'); base.wait_file('client-result.json', 30); base.wait_file('server-result.json', 30)
        verify(); outcome['production_bytes_unchanged_after_run'] = True
        outcome['no_overlap_across_close_and_reopen'] = True
        outcome['status'] = 'passed'
    except Exception as failure:
        import re
        code = str(failure); outcome['failure_code'] = code if re.fullmatch(r'[A-Z0-9_]{1,100}', code) else 'INTERRUPTION_SUPERVISOR_FAILURE'
        print('NOMNOM_INTERRUPTION_FAILURE ' + outcome['failure_code'], flush=True)
    finally:
        if capture:
            capture.close(); outcome['continuous_audio'] = base.audio_stats(capture.path)
            outcome['continuous_audio']['capture'] = 'One uninterrupted original PulseAudio monitor PCM stream wrapped as WAV; no splicing or synthesized replacement'
        for _, process in reversed(base.PROCESSES): base.stop(process)
        for log in base.LOGS: log.close()
        base.diagnostics(); write(SHARED / 'supervisor-result.json', outcome)
    print('NOMNOM_INTERRUPTION_SUPERVISOR ' + outcome['status'], flush=True)
    if outcome['status'] != 'passed': raise SystemExit(1)


if __name__ == '__main__': main()
