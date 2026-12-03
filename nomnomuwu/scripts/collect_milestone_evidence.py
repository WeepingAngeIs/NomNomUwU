#!/usr/bin/env python3
"""Bind original ordinary-intake milestone captures to the unchanged packaged beta.6."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from milestone_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/milestone-evidence'
SUITE = 'exact-beta6-ordinary-food-milestone-v1'
# name, role, action, capture, cumulative completed intakes, eater hunger, unique count, earned hearts
SCENARIOS = [
    ('fresh-milestone-journal', 'a', 'open_journal', '01-fresh-milestone-journal.png', 0, 1, 0, 0),
    ('ordinary-first-bread', 'a', 'eat_food', None, 1, 6, 1, 0),
    ('ordinary-second-apple', 'a', 'eat_food', None, 2, 10, 2, 0),
    ('two-distinct-before-repeat', 'a', 'open_journal', '02-two-distinct-before-repeat.png', 2, 10, 2, 0),
    ('ordinary-repeated-bread', 'a', 'eat_food', '03-repeated-bread-health.png', 3, 15, 2, 0),
    ('repeated-food-journal-unchanged', 'a', 'open_journal', '04-repeated-food-journal.png', 3, 15, 2, 0),
    ('ordinary-carrot-crosses-milestone', 'a', 'eat_food', '05-milestone-health.png', 4, 18, 3, 1),
    ('earned-heart-journal', 'a', 'open_journal', '06-earned-heart-journal.png', 4, 18, 3, 1),
    ('ordinary-repeated-carrot-no-second-reward', 'a', 'eat_food', '07-repeated-carrot-one-heart.png', 5, 20, 3, 1),
    ('stable-one-heart-journal', 'a', 'open_journal', '08-stable-one-heart-journal.png', 5, 20, 3, 1),
    ('observer-progress-unchanged', 'b', 'open_journal', '09-observer-progress-unchanged.png', 5, 20, 3, 1),
]
ORDER = ['minecraft:bread', 'minecraft:apple', 'minecraft:bread', 'minecraft:carrot', 'minecraft:carrot']


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 12, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
                'scope': 'One existing default milestone through ordinary Survival self-eating. Repeated Bread stays at two unique foods; first Carrot reaches three and adds one permanent heart (+2 maximum health); repeated Carrot leaves the same single reward. Authoritative server, actual received journal and visible health HUD must agree.',
                'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
                'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                                      'overall_conclusion': 'success', 'rerun': False,
                                      'scope': 'Complete original beta.6 rejoin bundle with all nested meal, opt-out, cookbook and historical evidence.'},
                'gaps': ['One unchanged default milestone in the approved synthetic fixture; not full-pack adaptive balance coverage.',
                         'No death, server restart or crash-recovery persistence test in this run.',
                         'No shared-meal, refusal, reconnect, cookbook layout/navigation or audio rerun; prior originals retain their own scope.',
                         'Exact approved EMI binary/source/checksum unavailable; EMI absent.',
                         'No TEST, live, Windows or personal-PC run.']}
    outcomes = {name: os.environ.get('NOM_' + name.upper() + '_OUTCOME', 'unknown')
                for name in ('inputs', 'fingerprint', 'fixtures', 'connected', 'jar_audit')}
    manifest['workflow_outcomes'] = outcomes
    for name, value in outcomes.items():
        check(value == 'success', 'Workflow step did not pass: ' + name)
    if record:
        write(OUT / 'results/input-provenance.json', record)
        for name, digest in record.get('prior_files', {}).items():
            p = DEST / PRIOR / name
            check(p.is_file() and identity(p)['sha256'] == digest, 'Retained original changed: ' + name)
        shutil.copytree(DEST / PRIOR, OUT / PRIOR, dirs_exist_ok=True)
        manifest['retained_evidence']['preserved_file_count'] = len(record.get('prior_files', {}))
        check(len(record.get('prior_files', {})) == 296, 'Complete prior 296-file evidence required')
        check(record.get('reconciliation', {}).get('status') == 'exact-beta6-ordinary-milestone-gap-confirmed', 'Reconciliation missing')
    else:
        issues.append('Verified input provenance unavailable')
    check((DEST / JAR).is_file() and identity(DEST / JAR) == {'bytes': BYTES, 'sha256': SHA}, 'Reused production archive differs')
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
        origins = p.get('origin', {}).get('code_sources', [])
        valid = (p.get('complete') and p.get('role') == role and p.get('origin', {}).get('kind') == 'packaged-jar'
                 and origins and all(o.get('matches_expected') and o.get('resource_bytes_match_archive') for o in origins)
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
        bound = check(valid, 'Complete packaged runtime proof missing: ' + role) and bound
    manifest['runtime_verified'] = bound
    server = data['server-result']
    check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
          and server.get('real_network_interactions') == 0 and server.get('suite') == SUITE,
          'Two real client roles and zero player-feeding interactions required')
    consumptions = server.get('ordinary_consumptions', [])
    check(server.get('ordinary_consumption_count') == 5 and [c.get('item') for c in consumptions] == ORDER
          and all(c.get('role') == 'a' and c.get('event') == 'LivingEntityUseItemEvent.Finish' for c in consumptions),
          'Exactly five vanilla completed eating events required')
    settings = server.get('unchanged_production_settings', {})
    check(settings.get('firstMilestone') == 3 and settings.get('heartsPerMilestone') == 1
          and settings.get('explicitMilestones') == [] and settings.get('laterPercentages') == [10, 20, 35, 50, 70, 90],
          'Existing default milestone/reward settings required')
    results = server.get('scenarios', [])
    check([s.get('scenario') for s in results] == [s[0] for s in SCENARIOS], 'Focused milestone sequence incomplete')
    commands = {role: {a.get('id'): a for a in data['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
    for role in ('a', 'b'):
        expected = [s[2] for s in SCENARIOS if s[1] == role] + ['finish']
        check([a.get('action') for a in commands[role].values()] == expected, 'Unexpected input actions for client ' + role)
    check(data['client-a-result'].get('checks', {}).get('ordinaryEatingThroughUseKey')
          and data['client-a-result'].get('checks', {}).get('journalOpenedWithJ'), 'Native ordinary eating and journal input required')
    for name, role, action, filename, eaten, hunger, unique, hearts in SCENARIOS:
        s = next((r for r in results if r.get('scenario') == name), {})
        ack = commands[role].get(s.get('command_id'), {}); facts = ack.get('facts', {})
        check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
              and s.get('real_network_interactions') == 0 and ack.get('ok')
              and facts.get('syntheticSnapshot') is False and facts.get('networkConnected') is True
              and facts.get('worldOpened') is True, 'Server/client step binding incomplete: ' + name)
        food_inventory = {item: ORDER.count(item) - ORDER[:eaten].count(item) for item in set(ORDER)}
        for who in ('a', 'b'):
            state = s.get(who, {}); awarded = hearts if who == 'a' else 0; count = unique if who == 'a' else 0
            expected = {'hunger': hunger if who == 'a' else 5, 'distinct_foods': count, 'bonus_hearts': awarded,
                        'earned_hearts': awarded, 'max_health': 20 + 2 * awarded, 'health': 20, 'max_health_base': 20,
                        'progress_offset': 0, 'granted_hearts': 0, 'meals_shared': 0, 'meals_fed': 0,
                        'shares_received': 0, 'feedings_received': 0, 'half_nutrition_remainder': 0,
                        'earned_milestones': ['milestone:0'] if awarded else [], 'earned_awards': [],
                        'food_hearts_modifier_present': bool(awarded), 'food_hearts_modifier_amount': 2 * awarded,
                        'food_hearts_modifier_operation': 'ADD_VALUE' if awarded else 'none',
                        'survival': True, 'operator': False}
            check(all(state.get(k) == v for k, v in expected.items()), 'Authoritative reward/progress/health mismatch: ' + name + '/' + who)
            check(set(state.get('tried_food_ids', [])) == (set(ORDER[:eaten]) if who == 'a' else set())
                  and state.get('food_inventory') == (food_inventory if who == 'a' else {item: 0 for item in set(ORDER)}),
                  'Authoritative discovery/inventory mismatch: ' + name + '/' + who)
        state = s.get(role, {}); local = facts.get('localMealState', {}); snapshot = facts.get('serverSnapshot', {})
        wanted_hearts, wanted_unique = (hearts, unique) if role == 'a' else (0, 0)
        next_threshold = 5 if wanted_hearts else 3
        check(local.get('hunger') == state.get('hunger') and local.get('saturation') == state.get('saturation')
              and local.get('health') == 20 and local.get('maxHealth') == 20 + 2 * wanted_hearts
              and local.get('foodInventory') == state.get('food_inventory')
              and facts.get('milestoneRewardMessages') == wanted_hearts,
              'Client nutrition/inventory/health/reward mismatch: ' + name)
        expected = {'triedCount': wanted_unique, 'progressCount': wanted_unique, 'earnedHearts': wanted_hearts,
                    'nextMilestone': next_threshold, 'foodsToNext': next_threshold - wanted_unique,
                    'feeds': 0, 'sharedMeals': 0, 'halfNutritionRemainder': 0}
        check(all(snapshot.get(k) == v for k, v in expected.items()), 'Received journal state disagrees with server: ' + name)
        if wanted_hearts:
            check(facts.get('documentedMilestoneMessage') is True
                  and facts.get('milestoneRewardText') == 'NomNomUwU: 1 food milestone reached! +1 permanent heart.',
                  'Documented reward notification missing or different: ' + name)
        if action == 'eat_food':
            check(facts.get('ordinaryUseKey') and facts.get('observedUsingItem') and facts.get('naturalRaycastNotEntity')
                  and facts.get('useActivations') == 1 and facts.get('afterCount') == facts.get('beforeCount', -10) - 1
                  and facts.get('item') == ORDER[eaten - 1], 'Ordinary one-item intake path not established: ' + name)
        else:
            book = facts.get('actualBook', {})
            check(book.get('tab') == 0 and book.get('rowCount') == wanted_unique and book.get('snapshotMatchesReceived')
                  and set(book.get('triedFoodIds', [])) == set(state.get('tried_food_ids', []))
                  and len(book.get('visibleRows', [])) == wanted_unique
                  and all('Tasted' in row.get('subtitle', '') for row in book.get('visibleRows', [])),
                  'Actual visible Tried rows disagree with server: ' + name)
        if filename is None:
            continue
        path = RUN / role / 'screenshots' / filename
        if not check(path.is_file(), 'Original screenshot missing: ' + filename):
            continue
        raw = path.read_bytes()
        check(raw[:8] == b'\x89PNG\r\n\x1a\n', 'Invalid original PNG: ' + filename)
        width, height = struct.unpack('>II', raw[16:24])
        detail = next((c for c in data['client-' + role + '-result'].get('captureDetails', []) if c['filename'] == filename), {})
        captured = (bound and detail.get('commandId') == s.get('command_id') and detail.get('framebufferWidth') == width
                    and detail.get('framebufferHeight') == height and detail.get('worldOpened') is True
                    and detail.get('networkConnected') is True and detail.get('syntheticSnapshot') is False
                    and 'capture:' + filename.removesuffix('.png') in data['runtime-' + role].get('checkpoints', []))
        check(captured, 'Original screenshot lacks completed runtime binding: ' + filename)
        dest = OUT / 'screenshots/food-milestone' / filename
        dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
        manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
                                       **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                       'production_commit': SOURCE_COMMIT, 'harness_commit': commit,
                                       'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                                       'client_facts': facts, 'capture_details': detail})
    manifest['milestone_result'] = {'verified': not issues, 'threshold': 3, 'reward_hearts': 1,
                                    'maximum_health_before': 20, 'maximum_health_after': 22,
                                    'ordinary_consumptions': consumptions, 'player_feeding_interactions': server.get('real_network_interactions'),
                                    'repeat_before_threshold_unique_count': 2, 'repeat_after_threshold_unique_count': 3,
                                    'final_milestone_keys': results[-1].get('a', {}).get('earned_milestones', []) if results else [],
                                    'reward_notifications': 1 if not issues else None}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 ordinary food milestone evidence', '',
             f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
             f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
             f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
             '## Focused boundary', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS in all three packaged-JAR processes.',
             'The eater starts with two Bread, one Apple, two Carrots, hunger 1 and no discoveries/hearts. Hotbar and held use keys drive all five intakes while naturally looking away from other players. No production consumption/progression method is called by the fixture.',
             'Passive server Finish events, remaining inventory, distinct-food sets, earned milestone keys and actual max-health attributes bind each completed intake. Current health stays 20; the extra maximum-health heart is initially empty.',
             'The actual journal is opened with J and its rendered Tried rows are read without injecting snapshots. The observer remains an ordinary connected Survival player and receives no progress or reward.',
             'Exactly one food milestone notification and one +2 max-health modifier must remain after repeated Carrot. Settings, reward values and production UI/JAR stay unchanged.', '',
             '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Server observations](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
              'The first Bread and Apple intakes have native-input/server results but no separate screenshot. The important before/repeat/threshold/after states have original framebuffer captures.',
              'Runtime proofs, input acknowledgements, event observations and original PNG hashes are in results/ and manifest.json.', '',
              '## Retained evidence', '',
              f'[Complete prior beta.6 evidence]({PRIOR}/index.md), run {REUSE_RUN}, all 296 original files retained byte-for-byte without rerunning.',
              'Nested meal, opt-out, reconnect, cookbook, narration, headless and failed-attempt evidence keeps its original run/JAR identity and scope. No screenshot is presented as proof of a headless result.', '',
              '## Scope limits', ''] + ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_MILESTONE_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
