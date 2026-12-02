#!/usr/bin/env python3
"""Bind original narration WAVs/PNGs to the unchanged JAR and preserve green tests."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
from narration_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, JAR, SHA, BYTES

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/narration-evidence'
SCENARIOS = {'journal': '01-journal-narration.png', 'cookbook': '02-cookbook-narration.png',
             'recipe': '03-recipe-narration.png', 'controls': '04-together-controls-narration.png'}
TERMS = {'journal': ('nomnomuwu', 'tried', 'bread'), 'cookbook': ('cookbook', 'revealed', 'bread'),
         'recipe': ('bread', 'ingredients', 'wheat', 'emi is not installed'), 'controls': ('together', 'accept food')}


def read(path):
    return json.loads(path.read_text()) if path.is_file() else None


def identity(path):
    return {'bytes': path.stat().st_size, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True); path.write_text(json.dumps(value, indent=2) + '\n')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    issues = []
    record = read(DEST / 'input-provenance.json')
    source = {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)}
    result = {'schema_version': 5, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete', 'repository': REPO,
              'run_id': os.environ['GITHUB_RUN_ID'], 'harness_commit': os.environ['GITHUB_SHA'],
              'run_url': f"https://github.com/{REPO}/actions/runs/{os.environ['GITHUB_RUN_ID']}",
              'production_source': source, 'production_jar': {'file': JAR, 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
              'scope': 'New audible native narration smoke in one real connected client on a fresh dedicated server.',
              'retained_two_client_evidence': {'run_id': str(SOURCE_RUN), 'commit': SOURCE_COMMIT, 'steps_passed': 38,
                                             'original_screenshots': 27, 'rerun': False, 'directory': 'prior-beta4-connected'},
              'screenshots': [], 'audio': [], 'issues': issues,
              'gaps': ['Installed EMI: no exact already-approved binary/source/checksum available; no substitute used.',
                       'This Linux runner smoke does not verify Anya\'s Windows audio hardware or full-pack behavior.',
                       'Audio signal and native text are verified; automated checks do not grade pronunciation or intelligibility.']}
    outcomes = {key: os.environ.get('NOM_' + key.upper() + '_OUTCOME', 'unknown')
                for key in ('inputs', 'audio_setup', 'fixtures', 'narration', 'jar_audit')}
    result['workflow_outcomes'] = outcomes
    issues.extend('Workflow step did not pass: ' + key for key, value in outcomes.items() if value != 'success')
    if record:
        write(OUT / 'results/input-provenance.json', record)
        previous = DEST / 'prior-beta4-connected'
        for name, sha in record['prior_files'].items():
            file = previous / name
            if not file.is_file() or identity(file)['sha256'] != sha: issues.append('Prior evidence file differs: ' + name)
        if previous.is_dir(): shutil.copytree(previous, OUT / 'prior-beta4-connected', dirs_exist_ok=True)
        result['retained_two_client_evidence']['preserved_file_count'] = len(record['prior_files'])
    else: issues.append('Verified candidate inputs unavailable')
    candidate = DEST / JAR
    if not candidate.is_file() or identity(candidate) != {'bytes': BYTES, 'sha256': SHA}:
        issues.append('Exact production archive is missing or changed')
    names = ['supervisor-result', 'runtime-server', 'runtime-client', 'server-result', 'client-result',
             'native-narrator', 'audio-runtime', 'utterances', 'selected-diagnostics'] + ['audio-' + s for s in SCENARIOS]
    data = {}
    for name in names:
        value = read(SHARED / (name + '.json')); data[name] = value
        if value is not None: write(OUT / 'results' / (name + '.json'), value)
    for name in ('supervisor-result', 'server-result', 'client-result'):
        if not data.get(name) or data[name].get('status') != 'passed': issues.append('Missing successful ' + name)
    runtime_bound = True
    for role in ('server', 'client'):
        proof = data.get('runtime-' + role)
        valid = (proof and proof.get('complete') and proof.get('production_jar', {}).get('sha256') == SHA
                 and proof.get('production_source', {}).get('commit') == SOURCE_COMMIT
                 and proof.get('production_source', {}).get('reused_without_rebuild') is True
                 and proof.get('harness_source', {}).get('commit') == os.environ['GITHUB_SHA']
                 and proof.get('harness_source', {}).get('run_id') == os.environ['GITHUB_RUN_ID']
                 and proof.get('minecraft') == '1.21.1' and proof.get('neoforge') == '21.1.249'
                 and proof.get('java', {}).get('runtime_version') == '21.0.13.1+2-LTS'
                 and proof.get('installed_emi') is False)
        if not valid: issues.append('Packaged runtime proof incomplete: ' + role); runtime_bound = False
    result['runtime_verified'] = runtime_bound
    native = data.get('native-narrator') or {}
    if not native.get('active') or native.get('implementation') != 'com.mojang.text2speech.NarratorLinux':
        issues.append('Active native Linux narrator not proven')
    runtime = data.get('audio-runtime') or {}
    if not runtime.get('loaded_flite_libraries'): issues.append('Client loaded flite library hashes missing')
    utterances = (data.get('utterances') or {}).get('utterances', [])
    client = data.get('client-result') or {}
    checkpoints = (data.get('runtime-client') or {}).get('checkpoints', [])
    for scenario, filename in SCENARIOS.items():
        spoken = [u for u in utterances if u.get('segment') == scenario and u.get('forwardedToNative')]
        text = '\n'.join(u['text'].lower() for u in spoken)
        text_ok = all(term in text for term in TERMS[scenario])
        if not text_ok: issues.append('Actual native narration missing expected content: ' + scenario)
        stats = data.get('audio-' + scenario) or {}
        audio = RUN / 'audio' / (scenario + '.wav')
        if audio.is_file():
            target = OUT / 'audio' / audio.name; target.parent.mkdir(exist_ok=True); shutil.copyfile(audio, target)
            signal_ok = (stats.get('status') == 'passed' and stats.get('active_seconds', 0) >= 1
                         and stats.get('rms', 0) > 0.001 and stats.get('peak', 0) > 0.01
                         and stats.get('sha256') == identity(audio)['sha256'])
            result['audio'].append({'scenario': scenario, 'file': str(target.relative_to(OUT)), **identity(target),
                                    'original_unmodified': True, 'run_id': result['run_id'],
                                    'harness_commit': result['harness_commit'], 'tested_jar_sha256': SHA,
                                    'runtime_bound': runtime_bound, 'signal_verified': signal_ok,
                                    'native_text_verified': text_ok, 'native_utterance_count': len(spoken),
                                    'signal_results': 'results/audio-' + scenario + '.json'})
            if not signal_ok: issues.append('Audible native speech not proven: ' + scenario)
        else: issues.append('Original audio missing: ' + scenario)
        image = RUN / 'client/screenshots' / filename
        if image.is_file():
            raw = image.read_bytes(); width, height = struct.unpack('>II', raw[16:24])
            target = OUT / 'screenshots/narration' / filename; target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(image, target)
            capture_bound = runtime_bound and ('capture:' + filename.removesuffix('.png')) in checkpoints
            result['screenshots'].append({'scenario': scenario, 'file': str(target.relative_to(OUT)), **identity(target),
                                          'width': width, 'height': height, 'original_unmodified': True,
                                          'run_id': result['run_id'], 'harness_commit': result['harness_commit'],
                                          'production_commit': SOURCE_COMMIT, 'tested_jar_sha256': SHA,
                                          'runtime_bound': capture_bound,
                                          'scope': 'Actual rendered connected client; server-owned discovery, no synthetic snapshot'})
            if not capture_bound: issues.append('Original screenshot lacks complete runtime binding: ' + scenario)
        else: issues.append('Original screenshot missing: ' + scenario)
    control = RUN / 'audio/silence-control.wav'
    if control.is_file():
        (OUT / 'audio').mkdir(exist_ok=True); shutil.copyfile(control, OUT / 'audio/silence-control.wav')
    silence = (data.get('supervisor-result') or {}).get('silence_control') or {}
    if silence.get('status') != 'passed': issues.append('Silent baseline not proven')
    result['silence_control'] = silence
    if not issues: result['status'] = 'complete'
    write(OUT / 'manifest.json', result)
    lines = ['# NomNomUwU audible cookbook narration evidence', '',
             f"Status: **{result['status']}**. [Hosted run {result['run_id']}]({result['run_url']}).", '',
             f"Harness commit: `{result['harness_commit']}`.",
             f"Production is the unchanged beta.4 from commit `{SOURCE_COMMIT}`, run `{SOURCE_RUN}`.",
             f"`{JAR}` — {BYTES:,} bytes — SHA-256 `{SHA}`.", '',
             '## New scope', '', result['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS. Original screenshots and sink-monitor WAVs are unmodified.',
             'The narrator observer forwards normal UI speech unchanged to the native flite implementation; it does not synthesize replacement speech.', '',
             '| Scenario | Original screenshot | Original audio |', '|---|---|---|']
    for scenario, filename in SCENARIOS.items():
        lines.append(f'| {scenario} | [{filename}](screenshots/narration/{filename}) | [{scenario}.wav](audio/{scenario}.wav) |')
    lines += ['', '## Retained two-client checks', '',
              '[Original complete beta.4 evidence](prior-beta4-connected/index.md) retains run 46835293160, 38 passing steps and 27 captures.',
              'The earlier 17 headless checks have no screenshots; the 11 synthetic UI captures keep their original separate scope.',
              'None of those passing checks were rerun for this narration-only batch.', '', '## Remaining gaps', '']
    lines += ['- ' + gap for gap in result['gaps']]
    if issues: lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_NARRATION_EVIDENCE ' + result['status'] + ' screenshots=' + str(len(result['screenshots'])) + ' audio=' + str(len(result['audio'])))
    if issues: raise SystemExit(1)


if __name__ == '__main__': main()
