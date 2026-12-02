#!/usr/bin/env python3
"""Bind one real shared meal and both journals to the unchanged beta.6 archive."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
from meal_share_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/meal-share-evidence'
SCENARIOS = [
    ('baseline-giver', 'a', 'meal_state', '01-giver-before-bread.png'),
    ('baseline-recipient', 'b', 'meal_state', '02-recipient-before-bread.png'),
    ('one-native-shared-bread', 'a', 'interact', '03-giver-after-share.png'),
    ('recipient-half-meal', 'b', 'meal_state', '04-recipient-after-share.png'),
    ('giver-tried-journal', 'a', 'open_journal', '05-giver-tried-bread.png'),
    ('recipient-tried-journal', 'b', 'open_journal', '06-recipient-tried-bread.png'),
]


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
    def check(ok, issue):
        if not ok:
            issues.append(issue)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 9, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
                'scope': 'One ordinary bread, one native Minecraft sneak/use interaction, two real TCP-connected clients; both local nutrition/inventories and actual Tried journals compared with server.',
                'screenshots': [], 'issues': issues,
                'reconciliation': record.get('reconciliation', {}),
                'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                                      'overall_conclusion': 'success', 'rerun': False,
                                      'scope': 'Original exact-beta6 cookbook margins/navigation plus nested beta.5 audio and earlier two-client/headless evidence; each retains its own run/JAR identity.'},
                'gaps': ['One ordinary meal only; no new cooldown, opt-out, harmful-food, modded-food or heart-milestone matrix.',
                         'Exact approved EMI binary/source/checksum unavailable; EMI absent.',
                         'No new narration/audio or cookbook margins/navigation checks; reuse prior evidence with original provenance.',
                         'No full-pack, Windows, TEST, live or personal-PC test. No Cupid reference or parity claim.']}
    outcomes = {name: os.environ.get('NOM_' + name.upper() + '_OUTCOME', 'unknown')
                for name in ('inputs', 'fingerprint', 'fixtures', 'connected', 'jar_audit')}
    manifest['workflow_outcomes'] = outcomes
    for name, value in outcomes.items():
        check(value == 'success', 'Workflow step did not pass: ' + name)
    if record:
        write(OUT / 'results/input-provenance.json', record)
        for name, digest in record['prior_files'].items():
            p = DEST / PRIOR / name
            check(p.is_file() and identity(p)['sha256'] == digest, 'Retained original changed: ' + name)
        shutil.copytree(DEST / PRIOR, OUT / PRIOR, dirs_exist_ok=True)
        manifest['retained_evidence']['preserved_file_count'] = len(record['prior_files'])
        check(record['reconciliation']['status'] == 'exact-beta6-two-client-gap-confirmed', 'Exact-build reconciliation missing')
    else:
        issues.append('Verified input provenance unavailable')
    check((DEST / JAR).is_file() and identity(DEST / JAR) == {'bytes': BYTES, 'sha256': SHA}, 'Reused candidate differs')
    data = {}
    for name in ('supervisor-result', 'server-result', 'client-a-result', 'client-b-result',
                 'runtime-server', 'runtime-a', 'runtime-b', 'selected-diagnostics', 'failure-a', 'failure-b'):
        data[name] = read(SHARED / (name + '.json')) or {}
        if data[name]:
            write(OUT / 'results' / (name + '.json'), data[name])
    for name in ('supervisor-result', 'server-result', 'client-a-result', 'client-b-result'):
        check(data[name].get('status') == 'passed', 'Missing successful ' + name)
    supervisor = data['supervisor-result']
    check(supervisor.get('production_rebuilt') is False and supervisor.get('production_bytes_unchanged_after_run')
          and supervisor.get('tested_jar_sha256') == SHA and supervisor.get('started_roles') == ['server', 'a', 'b'],
          'Three-process exact-JAR supervisor proof missing')
    bound = True
    for role in ('server', 'a', 'b'):
        p = data['runtime-' + role]; mod = p.get('mod', {})
        valid = (p.get('complete') and p.get('role') == role and p.get('origin', {}).get('kind') == 'packaged-jar'
                 and p.get('production_jar') == {'file': JAR, 'bytes': BYTES, 'sha256': SHA}
                 and p.get('production_source', {}).get('commit') == SOURCE_COMMIT
                 and p.get('production_source', {}).get('run_id') == str(SOURCE_RUN)
                 and p.get('production_source', {}).get('reused_without_rebuild') is True
                 and p.get('harness_source', {}).get('commit') == commit and p.get('harness_source', {}).get('run_id') == run
                 and p.get('minecraft') == '1.21.1' and p.get('neoforge') == '21.1.249'
                 and p.get('java', {}).get('runtime_version') == '21.0.13.1+2-LTS' and p.get('installed_emi') is False
                 and mod.get('version') == '0.1.0-beta.6' and mod.get('minecraft_range') == '[1.21.1]'
                 and mod.get('neoforge_range') == '[21.1.249]' and mod.get('java_range') == '[21,22)'
                 and mod.get('loader_range') == '[4,)')
        bound = check(valid, 'Complete packaged runtime identity missing: ' + role) and bound
    manifest['runtime_verified'] = bound
    server = data['server-result']
    check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
          and server.get('real_network_interactions') == 1 and server.get('suite') == 'exact-beta6-one-shared-bread-v1',
          'Expected exactly two real clients and one native interaction')
    results = server.get('scenarios', [])
    check([s.get('scenario') for s in results] == [s[0] for s in SCENARIOS], 'Focused scenario sequence incomplete')
    commands = {role: {a.get('id'): a for a in data['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
    all_uses = [a for role in ('a', 'b') for a in commands[role].values() if a.get('action') == 'interact']
    check(len(all_uses) == 1 and all_uses[0].get('facts', {}).get('useClicksIssued') == 1
          and all_uses[0].get('facts', {}).get('actualNaturalRaycast') is True
          and all_uses[0].get('facts', {}).get('sneakState') is True, 'Single natural sneak/use entry point missing')
    for i, (name, role, action, filename) in enumerate(SCENARIOS):
        s = next((r for r in results if r.get('scenario') == name), {})
        ack = commands[role].get(s.get('command_id'), {})
        facts = ack.get('facts', {})
        post = i >= 2
        check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
              and ack.get('ok') and facts.get('syntheticSnapshot') is False and facts.get('networkConnected') is True,
              'Server/client step binding incomplete: ' + name)
        for player in ('a', 'b'):
            actual = s.get(player, {})
            expected = {'hunger': 7 if post else 5, 'saturation': 3 if post else 0,
                        'distinct_foods': 1 if post else 0, 'bonus_hearts': 0, 'max_health': 20,
                        'half_nutrition_remainder': 1 if post else 0, 'meals_shared': 1 if post else 0,
                        'meals_fed': 0, 'feedings_received': 0, 'progress_offset': 0, 'granted_hearts': 0,
                        'tried_food_ids': ['minecraft:bread'] if post else [],
                        'bread_items': (1 if post else 2) if player == 'a' else 0, 'receiving_meals': True}
            check(all(actual.get(k) == v for k, v in expected.items()), 'Authoritative half-meal state differs: ' + name + '/' + player)
        local = facts.get('localMealState', {})
        check(local == {'hunger': 7 if post else 5, 'saturation': 3 if post else 0, 'maxHealth': 20,
                        'breadItems': ((1 if post else 2) if role == 'a' else 0)}, 'Client state differs from server: ' + name)
        if action == 'open_journal':
            snapshot, book = facts.get('serverSnapshot', {}), facts.get('actualBook', {})
            wanted = {'triedCount': 1, 'progressCount': 1, 'earnedHearts': 0, 'nextMilestone': 3, 'foodsToNext': 2,
                      'sharedMeals': 1, 'halfNutritionRemainder': 1, 'allowFeeding': True, 'feeds': 0}
            check(all(snapshot.get(k) == v for k, v in wanted.items()) and book.get('tab') == 0
                  and book.get('rowCount') == 1 and book.get('onlyTriedFood') == 'minecraft:bread'
                  and book.get('visibleItem') == 'minecraft:bread' and book.get('visibleTitle') == 'Bread'
                  and 'Tasted' in book.get('visibleSubtitle', '') and book.get('snapshotMatchesReceived') is True
                  and data['client-' + role + '-result'].get('checks', {}).get('journalOpenedWithJ'),
                  'Actual received Tried page differs from authoritative meal: ' + role)
        path = RUN / role / 'screenshots' / filename
        if not check(path.is_file(), 'Original screenshot missing: ' + filename):
            continue
        raw = path.read_bytes()
        check(raw[:8] == b'\x89PNG\r\n\x1a\n', 'Invalid original PNG: ' + filename)
        width, height = struct.unpack('>II', raw[16:24])
        detail = next((c for c in data['client-' + role + '-result'].get('captureDetails', []) if c['filename'] == filename), {})
        capture_bound = (bound and detail.get('commandId') == s.get('command_id')
                         and detail.get('framebufferWidth') == width and detail.get('framebufferHeight') == height
                         and detail.get('worldOpened') is True and detail.get('networkConnected') is True
                         and detail.get('syntheticSnapshot') is False
                         and 'capture:' + filename.removesuffix('.png') in data['runtime-' + role].get('checkpoints', []))
        check(capture_bound, 'Original screenshot lacks completed runtime binding: ' + filename)
        dest = OUT / 'screenshots/meal-share' / filename
        dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
        manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
                                        **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                        'production_commit': SOURCE_COMMIT, 'harness_commit': commit,
                                        'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': capture_bound,
                                        'client_facts': facts, 'capture_details': detail})
    manifest['meal_result'] = {'food': 'minecraft:bread', 'whole_food_nutrition': 5, 'whole_food_saturation': 6,
                               'per_player': {'hunger_before': 5, 'hunger_after': 7, 'stored_half_hunger_points': 1,
                                              'saturation_before': 0, 'saturation_after': 3, 'first_taste_credits': 1,
                                              'progress_to_first_heart': '1 of 3', 'bonus_hearts': 0},
                               'items_before': 2, 'items_after': 1, 'items_consumed': 1,
                               'semantics': 'Existing odd-food rule retains 0.5 hunger per player for the next shared odd meal; no rule change.',
                               'verified': not issues}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 shared-meal evidence', '',
             f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
             f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
             f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
             '## New focused check', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS in all three packaged-JAR processes.',
             'Both players start with hunger 5, saturation 0, no tried foods and no bonus hearts. Giver holds two bread; recipient has none.',
             'After one native sneak/use: giver holds one bread; recipient none. Each has hunger 7, saturation 3, one stored half hunger point, one Bread discovery and one shared-meal credit.',
             'Each actual Tried page opened with J shows Bread as Tasted, 1/3 first-heart progress, and zero bonus hearts. Read-only inspection compares both received screen snapshots with server records.',
             'No direct handler calls, synthetic snapshots, progress injection, extra meals or production code changes.', '',
             '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Server observations](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
              'Complete runtime proofs for server/A/B and original screenshot hashes are in manifest.json and results/.', '',
              '## Reconciled and retained evidence', '',
              f'[Original cookbook bundle]({PRIOR}/index.md), run {REUSE_RUN}: all source files retained byte-for-byte; no margins/navigation rerun.',
              'Prior actual two-client checks run 46835293160 used beta.4 SHA a74cb2f9e732e62ba6842b7b157c1f8de0bad2832b495012dee500a75bb2eca3, not this beta.6 digest.',
              'Nested older audio, unit/headless and visual evidence retain original run/JAR/scope. Headless results have no screenshots; separate visual demos are not headless proof.', '',
              '## Remaining scope limits', '']
    lines += ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_MEAL_SHARE_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
