#!/usr/bin/env python3
"""Bind continuous close/reopen audio and original captures to the reused candidate."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
from interruption_inputs import PRIOR_RUN, PRIOR_COMMIT
from narration_inputs import DEST, SOURCE_RUN, SOURCE_COMMIT, JAR, SHA, BYTES, REPO

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/interruption-evidence'
SCENARIOS = {'open-cookbook': '01-cookbook-before-close.png', 'close-escape': '02-world-after-escape.png',
             'reopen': '03-book-reopened.png', 'close-done': '04-world-after-done.png'}


def read(path):
    return json.loads(path.read_text()) if path.is_file() else None


def identity(path):
    return {'bytes': path.stat().st_size, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True); path.write_text(json.dumps(value, indent=2) + '\n')


def main():
    global JAR, SHA, BYTES, SOURCE_RUN, SOURCE_COMMIT
    OUT.mkdir(parents=True, exist_ok=True); issues = []
    run_id, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    connected_run = str(SOURCE_RUN)
    close_fix = os.environ.get('NOM_NARRATION_CLOSE_FIX') == 'true'
    record = read(DEST / 'input-provenance.json')
    if close_fix:
        if record and record.get('rebuilt') and record.get('only_book_close_and_version_changed'):
            JAR, SHA, BYTES = (record['production_jar'][k] for k in ('file', 'sha256', 'bytes'))
            SOURCE_RUN, SOURCE_COMMIT = run_id, commit
        else: issues.append('New close-fix candidate fingerprint unavailable')
    manifest = {'schema_version': 6, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run_id, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run_id}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'bytes': BYTES, 'sha256': SHA, 'rebuilt': close_fix},
                'scope': 'Escape and Done close during native speech, then reopen; one real connected graphical client.',
                'retained_evidence': {'run_id': str(PRIOR_RUN), 'commit': PRIOR_COMMIT, 'rerun': False,
                                      'directory': 'prior-narration', 'narration_captures': 4, 'narration_audio': 4,
                                      'nested_two_client_run': connected_run, 'two_client_steps': 38, 'two_client_captures': 27,
                                      'tested_jar_version': '0.1.0-beta.4'},
                'screenshots': [], 'audio': [], 'issues': issues,
                'gaps': ['Installed EMI unavailable: no exact already-approved binary/source/checksum; no substitute used.',
                         'This verifies Linux native output across screen close/reopen, not every mid-page interruption pattern.',
                         'Full-pack and Windows audio behavior remain unverified. Pronunciation/intelligibility are not graded.']}
    outcomes = {key: os.environ.get('NOM_' + key.upper() + '_OUTCOME', 'unknown')
                for key in ('inputs', 'audio_setup', 'fixtures', 'narration', 'jar_audit')}
    if close_fix:
        outcomes.update({key: os.environ.get('NOM_' + key.upper() + '_OUTCOME', 'unknown')
                         for key in ('candidate_build', 'fingerprint')})
    manifest['workflow_outcomes'] = outcomes
    issues.extend('Workflow step did not pass: ' + k for k, v in outcomes.items() if v != 'success')
    if record:
        write(OUT / 'results/input-provenance.json', record)
        previous = DEST / 'prior-narration'
        for name, sha in record['prior_files'].items():
            p = previous / name
            if not p.is_file() or identity(p)['sha256'] != sha: issues.append('Prior evidence changed: ' + name)
        shutil.copytree(previous, OUT / 'prior-narration', dirs_exist_ok=True)
        manifest['retained_evidence']['preserved_file_count'] = len(record['prior_files'])
        if close_fix:
            audit = read(DEST / 'close-fix-audit.json')
            if not audit or audit.get('status') != 'passed': issues.append('Narrow production change audit missing')
            else: write(OUT / 'results/close-fix-audit.json', audit); manifest['production_entry_audit'] = audit
            failure = record.get('baseline_failure')
            if not failure: issues.append('Original beta.4 failure evidence missing')
            else:
                previous = DEST / 'beta4-close-failure'
                for name, sha in failure['files'].items():
                    p = previous / name
                    if not p.is_file() or identity(p)['sha256'] != sha: issues.append('Baseline failure original changed: ' + name)
                shutil.copytree(previous, OUT / 'beta4-close-failure', dirs_exist_ok=True)
                manifest['baseline_failure'] = failure
    else: issues.append('Verified inputs unavailable')
    candidate = DEST / JAR
    if not candidate.is_file() or identity(candidate) != {'bytes': BYTES, 'sha256': SHA}:
        issues.append('Exact production archive missing or changed')
    data = {}
    for name in ('supervisor-result', 'server-result', 'client-result', 'runtime-server', 'runtime-client',
                 'audio-runtime', 'native-narrator', 'native-events', 'utterances', 'audio-frame-timeline',
                 'close-escape-result', 'close-done-result', 'close-escape-input', 'close-done-input', 'selected-diagnostics'):
        data[name] = read(SHARED / (name + '.json'))
        if data[name] is not None: write(OUT / 'results' / (name + '.json'), data[name])
    for name in ('supervisor-result', 'server-result', 'client-result', 'close-escape-result', 'close-done-result'):
        if not data[name] or data[name].get('status') != 'passed': issues.append('Missing successful ' + name)
    bound = True
    for role in ('server', 'client'):
        p = data['runtime-' + role] or {}
        valid = (p.get('complete') and p.get('production_jar', {}).get('sha256') == SHA
                 and p.get('production_source', {}).get('commit') == SOURCE_COMMIT
                 and p.get('production_source', {}).get('reused_without_rebuild') is (not close_fix)
                 and p.get('harness_source', {}).get('commit') == commit
                 and p.get('harness_source', {}).get('run_id') == run_id
                 and p.get('minecraft') == '1.21.1' and p.get('neoforge') == '21.1.249'
                 and p.get('java', {}).get('runtime_version') == '21.0.13.1+2-LTS'
                 and p.get('installed_emi') is False)
        if not valid: issues.append('Packaged runtime proof incomplete: ' + role); bound = False
    manifest['runtime_verified'] = bound
    client = data['client-result'] or {}; supervisor = data['supervisor-result'] or {}
    if not (client.get('interruptionMode') and client.get('productionSpeechCallsMadeByFixture') == 0
            and client.get('nativeClearCallsMadeByFixture') == 0 and supervisor.get('fixture_invoked_native_stop_or_mute') is False):
        issues.append('Unmodified native narration/close path not proven')
    if not supervisor.get('no_overlap_across_close_and_reopen'): issues.append('No-overlap gate incomplete')
    native = data['native-narrator'] or {}
    if native.get('implementation') != 'com.mojang.text2speech.NarratorLinux' or not native.get('active'):
        issues.append('Active native flite narrator not proven')
    if not (data['audio-runtime'] or {}).get('loaded_flite_libraries'): issues.append('Loaded flite library hashes missing')
    if supervisor.get('silence_control', {}).get('status') != 'passed': issues.append('Silent pre-roll missing')
    manifest['close_results'] = supervisor.get('close_results', [])
    manifest['silence_control'] = supervisor.get('silence_control')
    path = RUN / 'audio/cookbook-close-reopen.wav'
    if path.is_file():
        dest = OUT / 'audio' / path.name; dest.parent.mkdir(exist_ok=True); shutil.copyfile(path, dest)
        stats = supervisor.get('continuous_audio', {})
        valid = stats.get('sha256') == identity(path)['sha256'] and stats.get('active_seconds', 0) >= 1
        if not valid: issues.append('Continuous audio identity/signal incomplete')
        manifest['audio'].append({'file': 'audio/' + path.name, **identity(path), 'run_id': run_id,
                                  'harness_commit': commit, 'tested_jar_sha256': SHA, 'runtime_bound': bound,
                                  'original_unmodified': True, 'continuous': True, 'signal_verified': valid,
                                  'no_overlap_verified': supervisor.get('no_overlap_across_close_and_reopen', False),
                                  'results': 'results/supervisor-result.json'})
    else: issues.append('Original continuous WAV missing')
    checkpoints = (data['runtime-client'] or {}).get('checkpoints', [])
    for scenario, filename in SCENARIOS.items():
        path = RUN / 'client/screenshots' / filename
        if not path.is_file(): issues.append('Original screenshot missing: ' + scenario); continue
        raw = path.read_bytes(); width, height = struct.unpack('>II', raw[16:24])
        dest = OUT / 'screenshots/interruption' / filename; dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, dest)
        captured = bound and 'capture:' + filename.removesuffix('.png') in checkpoints
        if not captured: issues.append('Screenshot lacks completed runtime proof: ' + scenario)
        manifest['screenshots'].append({'scenario': scenario, 'file': str(dest.relative_to(OUT)), **identity(dest),
                                        'width': width, 'height': height, 'run_id': run_id, 'harness_commit': commit,
                                        'production_commit': SOURCE_COMMIT, 'tested_jar_sha256': SHA,
                                        'original_unmodified': True, 'runtime_bound': captured,
                                        'scope': 'Actual connected client; screen close/reopen, no synthetic snapshot'})
    if not issues: manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU native narration interruption evidence', '',
             f"Status: **{manifest['status']}**. [Run {run_id}]({manifest['run_url']}).", '',
             f'Harness commit: `{commit}`. Production commit: `{SOURCE_COMMIT}`, source run `{SOURCE_RUN}`.',
             f'`{JAR}`: {BYTES:,} bytes; SHA-256 `{SHA}`. '
             + ('New narrow book-close fix, compiled in this run.' if close_fix else 'Production was not rebuilt.'), '',
             '## New test scope', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS.',
             'The fixture never directly calls narrator stop/clear/mute. Normal game input must clear the native queue.',
             'One uninterrupted original WAV includes silent pre-roll, audible cookbook speech, Escape, silence, reopen speech, Done, and silence.',
             'Each close allows up to one second for output to settle, then requires at least three seconds of measured silent PCM and no queued speech.',
             '[Original continuous WAV](audio/cookbook-close-reopen.wav). [Native call trace](results/native-events.json).', '',
             '| Scenario | Original capture |', '|---|---|']
    lines += [f'| {s} | [{f}](screenshots/interruption/{f}) |' for s, f in SCENARIOS.items()]
    lines += ['', '## Reused passing evidence', '',
              f'[Complete prior narration evidence](prior-narration/index.md), run {PRIOR_RUN}, retains its four originals and four WAVs.',
              'Its nested beta.4 two-client evidence retains 38 steps and 27 captures. No passing checks were rerun; these retain their original beta.4 identity.',
              'Earlier headless checks have logs/results and no screenshots; synthetic UI images retain their own scope.', '',
              '## Remaining gaps', ''] + ['- ' + g for g in manifest['gaps']]
    if issues: lines += ['', '## Incomplete checks', ''] + ['- ' + i for i in issues]
    if close_fix:
        lines += ['', '## Before-fix evidence', '',
                  'The beta4-close-failure directory preserves the original WAV, PNGs and diagnostics from run 46933614365.',
                  'That failed run has incomplete runtime proofs. Its manifest is retained unchanged and is not passing candidate evidence.',
                  'Its duplicate nested green bundle is retained once at ../prior-narration; no original capture/result bytes were altered.']
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_INTERRUPTION_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues: raise SystemExit(1)


if __name__ == '__main__': main()
