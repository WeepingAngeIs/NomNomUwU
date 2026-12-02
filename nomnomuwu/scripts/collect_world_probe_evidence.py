#!/usr/bin/env python3
"""Bind the narrow world probe to exact beta.6 and preserve all completed evidence."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
from world_probe_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, JAR, SHA, BYTES

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/world-probe-evidence'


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
    manifest = {'schema_version': 8, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
                'scope': 'Narrow world-margin comparison only: stable camera, native J/Tab/Enter/Escape, live fixture blocks, normal and compact GUI sizes.',
                'screenshots': [], 'issues': issues,
                'retained_evidence': {'directory': 'prior-world-view', 'run_id': str(SOURCE_RUN), 'commit': SOURCE_COMMIT,
                                      'overall_conclusion': 'failure', 'native_sequence': 'passed',
                                      'native_commands': 33, 'original_captures': 22, 'rerun': False,
                                      'scope': 'Completed native layout/motion/settings sequence; source pixel gate failed. Original bundle includes all beta.5 audio and older evidence.'},
                'gaps': ['No actual Cupid storybook reference available; existing original illustrated style preserved.',
                         'Exact approved EMI binary/source/checksum unavailable; no substitute installed.',
                         'No new audio recording in this visual probe. Prior actual beta.5 audio retains its original run/JAR identity.',
                         'Full-pack, Windows and other resolutions remain outside this disposable fixture scope.']}
    outcomes = {name: os.environ.get('NOM_' + name.upper() + '_OUTCOME', 'unknown')
                for name in ('inputs', 'audio_setup', 'fingerprint', 'fixtures', 'world_view', 'pixels', 'jar_audit')}
    manifest['workflow_outcomes'] = outcomes
    issues.extend('Workflow step did not pass: ' + k for k, v in outcomes.items() if v != 'success')
    if record:
        write(OUT / 'results/input-provenance.json', record)
        for name, digest in record['prior_files'].items():
            p = DEST / 'prior-world-view' / name
            if not p.is_file() or identity(p)['sha256'] != digest: issues.append('Prior original changed: ' + name)
        shutil.copytree(DEST / 'prior-world-view', OUT / 'prior-world-view', dirs_exist_ok=True)
        manifest['retained_evidence']['preserved_file_count'] = len(record['prior_files'])
    else: issues.append('Exact verified source evidence unavailable')
    audit = read(DEST / 'world-view-audit.json')
    if audit:
        write(OUT / 'results/world-view-audit.json', audit); manifest['production_entry_audit'] = audit
    if not audit or not (audit.get('status') == 'passed' and audit.get('candidate_sha256') == SHA
                         and audit.get('narration_removed_method_unchanged') and audit.get('page_turn_bytecode_unchanged')):
        issues.append('Source cleanup and motion audit incomplete')
    if not (DEST / JAR).is_file() or identity(DEST / JAR) != {'bytes': BYTES, 'sha256': SHA}:
        issues.append('Exact reused candidate changed')
    data = {}
    for name in ('supervisor-result', 'client-result', 'server-result', 'runtime-client', 'runtime-server',
                 'world-pixel-result', 'native-events', 'native-narrator', 'utterances', 'audio-runtime', 'selected-diagnostics'):
        data[name] = read(SHARED / (name + '.json'))
        if data[name] is not None: write(OUT / 'results' / (name + '.json'), data[name])
    for name in ('supervisor-result', 'client-result', 'server-result', 'world-pixel-result'):
        if not data[name] or data[name].get('status') != 'passed': issues.append('Missing successful ' + name)
    bound = True
    for role in ('client', 'server'):
        p = data['runtime-' + role] or {}; mod = p.get('mod', {})
        valid = (p.get('complete') and p.get('origin', {}).get('kind') == 'packaged-jar'
                 and p.get('production_jar', {}).get('sha256') == SHA and p.get('production_jar', {}).get('bytes') == BYTES
                 and p.get('production_source', {}).get('commit') == SOURCE_COMMIT
                 and p.get('production_source', {}).get('run_id') == str(SOURCE_RUN)
                 and p.get('production_source', {}).get('reused_without_rebuild') is True
                 and p.get('harness_source', {}).get('commit') == commit and p.get('harness_source', {}).get('run_id') == run
                 and p.get('minecraft') == '1.21.1' and p.get('neoforge') == '21.1.249'
                 and p.get('java', {}).get('runtime_version') == '21.0.13.1+2-LTS' and p.get('installed_emi') is False
                 and mod.get('version') == '0.1.0-beta.6' and mod.get('minecraft_range') == '[1.21.1]'
                 and mod.get('neoforge_range') == '[21.1.249]' and mod.get('java_range') == '[21,22)'
                 and mod.get('loader_range') == '[4,)')
        if not valid: issues.append('Fresh packaged runtime proof incomplete: ' + role); bound = False
    manifest['runtime_verified'] = bound
    client, supervisor = data['client-result'] or {}, data['supervisor-result'] or {}
    if not (client.get('worldProbeMode') and client.get('nativeMouseClicks') == 0
            and client.get('normalKeyboardEvents', 0) >= 8 and client.get('nativeClearCallsMadeByFixture') == 0):
        issues.append('Required normal-keyboard/no-direct-clear probe incomplete')
    closes = [c for c in supervisor.get('commands', []) if c.get('action') == 'ui-close']
    if len(closes) != 2 or not all(c.get('facts', {}).get('normalLifecycleClearedNarration') for c in closes):
        issues.append('Normal close cleanup missing at either size')
    manifest['normal_close_results'] = closes
    info = {c['file']: c for c in client.get('captures', [])}
    for ack in supervisor.get('commands', []):
        f = ack.get('facts', {})
        if f.get('capture') and f['capture'] not in info: info[f['capture']] = {'uiFacts': f}
    checkpoints = (data['runtime-client'] or {}).get('checkpoints', [])
    for case in ('normal', 'compact'):
        for name in ('01-world-before', '03-cookbook', '04-live-world', '11-world-after'):
            filename = case + '-' + name + '.png'; path = RUN / 'client/screenshots' / filename
            if not path.is_file(): issues.append('Original capture missing: ' + filename); continue
            raw = path.read_bytes(); width, height = struct.unpack('>II', raw[16:24])
            dest = OUT / 'screenshots/world-probe' / filename; dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, dest)
            captured = bound and 'capture:' + filename.removesuffix('.png') in checkpoints
            if not captured: issues.append('Capture lacks completed proof: ' + filename)
            manifest['screenshots'].append({'scenario': case + '/' + name, 'file': str(dest.relative_to(OUT)),
                                            **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                            'production_commit': SOURCE_COMMIT, 'harness_commit': commit,
                                            'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                                            'ui': info.get(filename, {}).get('uiFacts', {})})
    pixels = data['world-pixel-result']
    if pixels:
        manifest['pixel_results'] = {'status': pixels['status'],
                                    'outside_book_comparisons': len(pixels['outside_book_comparisons']),
                                    'live_world_comparisons': len(pixels['live_world_comparisons']),
                                    'results': 'results/world-pixel-result.json'}
    if not issues: manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU world-visible cookbook evidence', '',
             f"Status: **{manifest['status']}**. [Fresh probe run {run}]({manifest['run_url']}).",
             f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}, build/source run {SOURCE_RUN}.',
             f'{JAR}: {BYTES} bytes; SHA-256 {SHA}. Reused without rebuilding.', '',
             '## New narrow probe', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS.',
             'Normal 1280×720 / GUI 640×360: 64 logical pixels of world on each side.',
             'Compact 960×720 / GUI 320×240: 24 logical pixels of world on each side; font is not scaled down.',
             'The camera is reset only before each closed-world control. It never resets while the book is open.',
             'Both sides must match the corresponding closed-world control at the same camera angle and show live vanilla block changes.',
             'World-only sampling excludes timed vanilla toasts and chat/HUD. Explicit tolerance: 99.5% of pixels within 8 levels per channel and mean difference at most 3/255.',
             '[Pixel measurements](results/world-pixel-result.json). [Fresh native inputs](results/client-result.json).', '',
             '| Scenario | Original capture |', '|---|---|']
    lines += [f"| {s['scenario']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '## Preserved original broad input results', '',
              f'[Original source bundle](prior-world-view/index.md), run {SOURCE_RUN}, retains 33 passing input steps and 22 captures.',
              'That workflow failed its original pixel-control comparison; it is not relabeled as an overall green run.',
              'The narrow probe above fixes camera drift/control sampling and does not repeat the completed recipe, Together/motion or settings sequence.',
              'Source bytecode audit preserves beta.5 narration cleanup and page-turn behavior; fresh normal close events still clear native narration.',
              'Nested original beta.5 WAV and older two-client evidence retain their original candidate/run identities.',
              'Historical headless checks have results and no screenshots; separate synthetic UI captures retain their scope.', '', '## Gaps', '']
    lines += ['- ' + gap for gap in manifest['gaps']]
    if issues: lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_WORLD_PROBE_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues: raise SystemExit(1)


if __name__ == '__main__': main()
