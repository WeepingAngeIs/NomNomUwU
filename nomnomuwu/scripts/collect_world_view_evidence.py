#!/usr/bin/env python3
"""Consolidate original hosted world/book captures and unchanged prior evidence."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
from world_view_inputs import DEST, REPO, PRIOR_RUN, PRIOR_COMMIT, JAR, VERSION

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/world-view-evidence'
NAMES = ['01-world-before', '02-journal', '03-cookbook', '04-live-world', '05-recipe', '06-together',
         '07-page-turn', '08-reduced-motion', '09-settings', '10-settings-next', '11-world-after']


def read(path):
    return json.loads(path.read_text()) if path.is_file() else None


def identity(path):
    return {'bytes': path.stat().st_size, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + '\n')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    record = read(DEST / 'input-provenance.json') or {}
    candidate = record.get('production_jar', {'file': JAR, 'version': VERSION})
    manifest = {'schema_version': 7, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': commit, 'run_id': run},
                'production_jar': candidate, 'screenshots': [], 'issues': issues,
                'scope': 'One real graphical client on disposable dedicated server: journal, cookbook, recipe, Together and settings at two GUI sizes; original world controls and native input.',
                'reference_scope': 'Preserved original illustrated book; no actual Cupid storybook reference was available for a visual match.',
                'retained_evidence': {'run_id': str(PRIOR_RUN), 'commit': PRIOR_COMMIT,
                                      'directory': 'prior-beta5', 'rerun': False,
                                      'scope': 'Complete beta.5 audio-close evidence and all nested beta.4 narration/two-client and earlier evidence, retaining original identities'},
                'gaps': ['Exact approved EMI binary/source/checksum unavailable; no substitute installed.',
                         'New batch records visual/native-input results and native clear calls, not a new audio recording. Original beta.5 actual audio remains under prior-beta5.',
                         'Full Unyielding pack, Windows and other resolutions remain outside this fixture scope.']}
    outcomes = {name: os.environ.get('NOM_' + name.upper() + '_OUTCOME', 'unknown')
                for name in ('inputs', 'audio_setup', 'candidate_build', 'fingerprint', 'fixtures', 'world_view', 'pixels', 'jar_audit')}
    manifest['workflow_outcomes'] = outcomes
    issues.extend('Workflow step did not pass: ' + k for k, v in outcomes.items() if v != 'success')
    if record:
        write(OUT / 'results/input-provenance.json', record)
        for name, digest in record.get('prior_files', {}).items():
            p = DEST / 'prior-beta5' / name
            if not p.is_file() or identity(p)['sha256'] != digest: issues.append('Prior original changed: ' + name)
        if (DEST / 'prior-beta5').is_dir():
            shutil.copytree(DEST / 'prior-beta5', OUT / 'prior-beta5', dirs_exist_ok=True)
            manifest['retained_evidence']['preserved_file_count'] = len(record['prior_files'])
        else: issues.append('Complete prior evidence unavailable')
    audit = read(DEST / 'world-view-audit.json')
    if audit:
        write(OUT / 'results/world-view-audit.json', audit); manifest['production_entry_audit'] = audit
    if not audit or not (audit.get('status') == 'passed' and audit.get('narration_removed_method_unchanged')
                         and audit.get('page_turn_bytecode_unchanged')):
        issues.append('Narrow change/cleanup preservation audit incomplete')
    path = DEST / JAR
    if not path.is_file() or any(identity(path).get(k) != candidate.get(k) for k in ('bytes', 'sha256')):
        issues.append('Exact candidate archive missing or changed')
    data = {}
    for name in ('supervisor-result', 'client-result', 'server-result', 'runtime-client', 'runtime-server',
                 'world-pixel-result', 'native-events', 'native-narrator', 'utterances', 'audio-runtime', 'selected-diagnostics'):
        data[name] = read(SHARED / (name + '.json'))
        if data[name] is not None: write(OUT / 'results' / (name + '.json'), data[name])
    for name in ('supervisor-result', 'client-result', 'server-result', 'world-pixel-result'):
        if not data[name] or data[name].get('status') != 'passed': issues.append('Missing successful ' + name)
    bound = True
    for role in ('client', 'server'):
        proof = data['runtime-' + role] or {}
        mod = proof.get('mod', {})
        valid = (proof.get('complete') and proof.get('origin', {}).get('kind') == 'packaged-jar'
                 and proof.get('production_jar', {}).get('sha256') == candidate.get('sha256')
                 and proof.get('production_jar', {}).get('bytes') == candidate.get('bytes')
                 and proof.get('production_source', {}).get('commit') == commit
                 and proof.get('production_source', {}).get('run_id') == run
                 and proof.get('harness_source', {}).get('commit') == commit
                 and proof.get('harness_source', {}).get('run_id') == run
                 and proof.get('minecraft') == '1.21.1' and proof.get('neoforge') == '21.1.249'
                 and proof.get('java', {}).get('runtime_version') == '21.0.13.1+2-LTS'
                 and proof.get('installed_emi') is False
                 and mod.get('version') == VERSION and mod.get('minecraft_range') == '[1.21.1]'
                 and mod.get('neoforge_range') == '[21.1.249]' and mod.get('java_range') == '[21,22)'
                 and mod.get('loader_range') == '[4,)')
        if not valid: issues.append('Packaged runtime proof incomplete: ' + role); bound = False
    manifest['runtime_verified'] = bound
    client, supervisor = data['client-result'] or {}, data['supervisor-result'] or {}
    if not (client.get('worldViewMode') and client.get('nativeMouseClicks', 0) >= 15
            and client.get('nativeScrollEvents', 0) >= 4 and client.get('nativeClearCallsMadeByFixture') == 0):
        issues.append('Required native input/lifecycle coverage incomplete')
    closes = [c for c in supervisor.get('commands', []) if c.get('action') == 'ui-close']
    if len(closes) != 2 or not all(c.get('facts', {}).get('normalLifecycleClearedNarration') for c in closes):
        issues.append('Normal close cleanup not retained at both sizes')
    manifest['normal_close_results'] = closes
    info = {c['file']: c for c in client.get('captures', [])}
    for ack in supervisor.get('commands', []):
        f = ack.get('facts', {})
        if f.get('capture') not in info and f.get('capture'):
            info[f['capture']] = {'uiFacts': f}
    checkpoints = (data['runtime-client'] or {}).get('checkpoints', [])
    for case in ('normal', 'compact'):
        for scenario in NAMES:
            filename = case + '-' + scenario + '.png'
            path = RUN / 'client/screenshots' / filename
            if not path.is_file(): issues.append('Original screenshot missing: ' + filename); continue
            raw = path.read_bytes(); width, height = struct.unpack('>II', raw[16:24])
            dest = OUT / 'screenshots/world-view' / filename; dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, dest)
            captured = bound and 'capture:' + filename.removesuffix('.png') in checkpoints
            if not captured: issues.append('Screenshot lacks completed runtime proof: ' + filename)
            manifest['screenshots'].append({'scenario': case + '/' + scenario, 'file': str(dest.relative_to(OUT)),
                                            **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                            'production_commit': commit, 'harness_commit': commit,
                                            'tested_jar_sha256': candidate.get('sha256'), 'original_unmodified': True,
                                            'runtime_bound': captured, 'scope': 'Actual connected client; original framebuffer PNG',
                                            'ui': info.get(filename, {}).get('uiFacts', {})})
    if data['world-pixel-result']:
        manifest['pixel_results'] = {'status': data['world-pixel-result']['status'],
                                    'outside_book_comparisons': len(data['world-pixel-result']['outside_book_comparisons']),
                                    'live_world_comparisons': len(data['world-pixel-result']['live_world_comparisons']),
                                    'results': 'results/world-pixel-result.json'}
    if not issues: manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU world-visible book evidence', '',
             f"Status: **{manifest['status']}**. [Run {run}]({manifest['run_url']}).",
             f'Production and harness commit: {commit}.', '',
             f"{JAR}: {candidate.get('bytes', 'unknown')} bytes; SHA-256 {candidate.get('sha256', 'unavailable')}.", '',
             '## Current scope', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS.',
             'Normal: 1280×720, GUI scale 2 (640×360). Compact: 960×720, GUI scale 3 (320×240).',
             'Native J opens the journal; normal mouse callbacks click chapters/recipes/settings and scroll pages. No synthetic snapshots.',
             'Both world margins are compared against unoccluded world controls. Vanilla fixture blocks change while the book remains open.',
             'Opaque local paper remains. No whole-screen tint/blur is allowed.',
             'The page turn remains 180 ms and reduced motion remains available. Compiled cleanup and turn behavior are compared with beta.5.',
             '[Pixel results](results/world-pixel-result.json). [Native input results](results/client-result.json).', '',
             '| Scenario | Original capture |', '|---|---|']
    for shot in manifest['screenshots']: lines.append(f"| {shot['scenario']} | [{Path(shot['file']).name}]({shot['file']}) |")
    lines += ['', '## Retained evidence', '',
              f'[Complete beta.5 bundle](prior-beta5/index.md), original run {PRIOR_RUN}, commit {PRIOR_COMMIT}.',
              'Its actual close/reopen WAV and all nested earlier narration/two-client captures retain their own candidate identities.',
              'Previously passing headless checks have results and no screenshots. Historical synthetic UI captures retain their separate scope.',
              'No earlier passing batch was rerun merely to repeat it.', '', '## Limits', '', manifest['reference_scope']]
    lines += ['- ' + gap for gap in manifest['gaps']]
    if issues: lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_WORLD_VIEW_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues: raise SystemExit(1)


if __name__ == '__main__': main()
