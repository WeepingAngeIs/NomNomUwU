#!/usr/bin/env python3
"""Bind one actual ordinary container split to the unchanged beta.6 archive."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from collect_restart_evidence import valid_runtime
from container_split_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/container-split-evidence'
SUITE = 'exact-beta6-container-split-v1'
SCENARIOS = [
    ('container-giver-baseline', 'a', 'meal_state', '01-giver-two-meals.png'),
    ('container-recipient-baseline', 'b', 'meal_state', '02-recipient-before-meal.png'),
    ('one-native-container-split', 'a', 'interact', '03-giver-one-bowl-one-meal.png'),
    ('container-recipient-half-meal', 'b', 'meal_state', '04-recipient-half-meal-no-bowl.png'),
    ('container-giver-tried-journal', 'a', 'open_journal', '05-giver-tried-container-meal.png'),
    ('container-recipient-tried-journal', 'b', 'open_journal', '06-recipient-tried-container-meal.png'),
]
FOODS = ['minecraft:mushroom_stew', 'minecraft:beetroot_soup', 'minecraft:rabbit_stew']


def near(actual, expected):
    return isinstance(actual, (int, float)) and abs(actual - expected) < 0.0001


def expected_inventory(food, role, shared):
    occupied = []
    if role == 'a':
        occupied = [{'slot': 0, 'item': 'minecraft:bowl' if shared else food, 'count': 1},
                    {'slot': 1, 'item': food, 'count': 1}]
    return {'totalSlots': 41, 'allSlotsMatchExpectedTransaction': True,
            'allOtherSlotsCountsAndComponentsUnchanged': True,
            'foodItems': (1 if shared else 2) if role == 'a' else 0,
            'remainderItems': 1 if role == 'a' and shared else 0, 'nonEmptySlots': occupied}


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 15, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
        'repository': REPO, 'run_id': run, 'harness_commit': commit,
        'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
        'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
        'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
        'scope': 'One native sneak/use split of an existing ordinary vanilla bowl meal, after a read-only runtime support audit. Both half-meals, one consumed item, exactly one bowl returned to giver, and two actual synchronized Tried journals. No prior case repeated.',
        'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
        'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                              'overall_conclusion': 'success', 'rerun': False,
                              'scope': 'Complete original exact beta.6 full-partner bundle and every nested original, including earlier failed attempts with their own status.'},
        'gaps': ['One ordinary container split with inventory space; no claim for full inventories, overflow drops, special effects or arbitrary modded handlers.',
                 'Prior Bread sharing, refusal, reconnect, heart, restart, cookbook and audio checks reused without repeating.',
                 'Exact approved EMI binary/source/checksum unavailable; EMI absent.',
                 'No TEST, live, Windows or personal-PC run.']}
    outcomes = {name: os.environ.get('NOM_' + name.upper() + '_OUTCOME', 'unknown')
                for name in ('inputs', 'fingerprint', 'fixtures', 'connected', 'jar_audit')}
    manifest['workflow_outcomes'] = outcomes
    if record:
        write(OUT / 'results/input-provenance.json', record)
        for name, digest in record.get('prior_files', {}).items():
            p = DEST / PRIOR / name
            check(p.is_file() and identity(p)['sha256'] == digest, 'Retained original changed: ' + name)
        shutil.copytree(DEST / PRIOR, OUT / PRIOR, dirs_exist_ok=True)
        manifest['retained_evidence']['preserved_file_count'] = len(record.get('prior_files', {}))
        check(len(record.get('prior_files', {})) == 358, 'Complete prior 358-file evidence required')
        check(record.get('reconciliation', {}).get('status') == 'exact-beta6-container-split-gap-confirmed', 'Reconciliation missing')
    else:
        issues.append('Verified input provenance unavailable')
    check((DEST / JAR).is_file() and identity(DEST / JAR) == {'bytes': BYTES, 'sha256': SHA}, 'Reused production archive differs')
    data = {}
    for name in ('supervisor-result', 'server-result', 'client-a-result', 'client-b-result', 'container-support',
                 'runtime-server', 'runtime-a', 'runtime-b', 'selected-diagnostics', 'failure-a', 'failure-b'):
        data[name] = read(SHARED / (name + '.json')) or {}
        if data[name]:
            write(OUT / 'results' / (name + '.json'), data[name])
    audit = data['container-support']
    manifest['container_support'] = audit
    identity_bound = True
    fixture_ids = []
    for role in ('server', 'a', 'b'):
        proof = data['runtime-' + role]
        # Ignore completion only for the explicitly separate identity audit. Never change the
        # original proof or count this as complete gameplay verification.
        identity_bound = check(valid_runtime({**proof, 'complete': True}, None, role, run, commit),
                               'Packaged runtime identity missing: ' + role) and identity_bound
        fixture_ids.append(proof.get('fixture_jar', {}))
    check(all(p and p == fixture_ids[0] for p in fixture_ids), 'Same packaged companion required in all processes')
    manifest['runtime_identity_verified'] = identity_bound
    check(audit.get('run_id') == run and audit.get('harness_commit') == commit
          and audit.get('tested_jar_sha256') == SHA and audit.get('gameplay_attempted_by_audit') is False
          and [a.get('food') for a in audit.get('candidates', [])] == FOODS, 'Bound read-only support audit missing')
    blocked = audit.get('status') == 'blocked'
    if blocked:
        check(audit.get('selected_food') == 'none'
              and all(c.get('supported_by_existing_split_rules') is False for c in audit.get('candidates', [])),
              'Support-blocked record inconsistent')
        manifest['runtime_verified'] = False
        manifest['container_split_result'] = {'verified': False, 'status': 'not-attempted',
            'blocker': audit.get('reason'), 'screenshots': 'None: runtime input support audit only; no gameplay split attempted.'}
        for name in ('inputs', 'fingerprint', 'fixtures'):
            check(outcomes[name] == 'success', 'Workflow prerequisite did not pass: ' + name)
        manifest['status'] = 'blocked' if not issues else 'incomplete'
    else:
        for name, value in outcomes.items():
            check(value == 'success', 'Workflow step did not pass: ' + name)
        for name in ('supervisor-result', 'server-result', 'client-a-result', 'client-b-result'):
            check(data[name].get('status') == 'passed', 'Missing successful ' + name)
        supervisor = data['supervisor-result']
        check(supervisor.get('production_rebuilt') is False and supervisor.get('production_bytes_unchanged_after_run')
              and supervisor.get('tested_jar_sha256') == SHA and supervisor.get('started_roles') == ['server', 'a', 'b'],
              'Three-process exact-JAR supervisor proof missing')
        bound = identity_bound and all(valid_runtime(data['runtime-' + role], None, role, run, commit) for role in ('server', 'a', 'b'))
        check(bound, 'Three completed packaged runtime proofs required for gameplay')
        manifest['runtime_verified'] = bound
        eligible = [c for c in audit.get('candidates', []) if c.get('supported_by_existing_split_rules')]
        selected = eligible[0] if eligible else {}
        food = audit.get('selected_food')
        nutrition, saturation = selected.get('nutrition', 0), selected.get('saturation', 0)
        check(audit.get('status') == 'supported' and food in FOODS and selected.get('food') == food
              and selected.get('finish_using_item_owner') == 'net.minecraft.world.item.Item'
              and selected.get('same_valid_food_values') is True and selected.get('effect_free') is True
              and 1 <= nutrition <= 40 and 0 <= saturation <= 20
              and selected.get('remainder') == 'minecraft:bowl' and selected.get('remainder_count') == 1,
              'Selected food must meet unchanged production ordinary-container rules')
        half_hunger, half_saturation = min(20, 5 + nutrition // 2), min(20, saturation / 2)
        server = data['server-result']
        check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
              and server.get('suite') == SUITE and server.get('real_network_interactions') == 1
              and server.get('ordinary_consumption_count') == 0 and server.get('native_split_claimed_by_production') is True
              and server.get('container_support') == audit, 'One real production-claimed split, zero fallback intakes and actual support required')
        settings = server.get('unchanged_production_settings', {})
        check(settings.get('sharingEnabled') is True and settings.get('feedingEnabled') is True
              and settings.get('firstMilestone') == 3 and settings.get('heartsPerMilestone') == 1
              and settings.get('cooldownTicks') == 20, 'Unchanged production settings required')
        results = server.get('scenarios', [])
        check([r.get('scenario') for r in results] == [s[0] for s in SCENARIOS], 'Focused sequence incomplete')
        commands = {role: {a.get('id'): a for a in data['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
        for role in ('a', 'b'):
            c = data['client-' + role + '-result']
            check(c.get('suite') == SUITE and [a.get('action') for a in commands[role].values()]
                  == [s[2] for s in SCENARIOS if s[1] == role] + ['finish'], 'Unexpected client actions: ' + role)
            check(c.get('checks', {}).get('journalOpenedWithJ') is True, 'Native journal input missing: ' + role)
        for i, (name, role, action, filename) in enumerate(SCENARIOS):
            s = next((r for r in results if r.get('scenario') == name), {})
            ack = commands[role].get(s.get('command_id'), {}); facts = ack.get('facts', {})
            shared = i >= 2
            hunger, sat = (half_hunger, min(half_hunger, half_saturation)) if shared else (5, 0)
            check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
                  and s.get('real_network_interactions') == (1 if i == 2 else 0)
                  and ack.get('ok') and facts.get('syntheticSnapshot') is False
                  and facts.get('worldOpened') is True and facts.get('networkConnected') is True,
                  'Actual server/client step binding missing: ' + name)
            for who in ('a', 'b'):
                state = s.get(who, {})
                expected = {'hunger': hunger, 'distinct_foods': int(shared), 'bonus_hearts': 0, 'max_health': 20,
                    'half_nutrition_remainder': nutrition % 2 if shared else 0, 'meals_shared': int(shared), 'meals_fed': 0,
                    'feedings_received': 0, 'shares_received': int(shared and who == 'b'), 'progress_offset': 0,
                    'granted_hearts': 0, 'tried_food_ids': [food] if shared else [], 'bread_items': 0,
                    'receiving_meals': True, 'nearby_dropped_item_entities': 0}
                check(all(state.get(k) == v for k, v in expected.items()) and near(state.get('saturation'), sat),
                      'Authoritative half meal/progression differs: ' + name + '/' + who)
                check(state.get('container_inventory') == expected_inventory(food, who, shared),
                      'Food/remainder conservation or full-slot comparison differs: ' + name + '/' + who)
            local = facts.get('localMealState', {})
            check(local.get('hunger') == hunger and near(local.get('saturation'), sat) and local.get('maxHealth') == 20
                  and local.get('breadItems') == 0 and facts.get('containerInventory') == s.get(role, {}).get('container_inventory')
                  and facts.get('everUsingItem') is False, 'Actual client nutrition/inventory/fallback mismatch: ' + name)
            if action == 'interact':
                check(facts.get('useClicksIssued') == 1 and facts.get('actualNaturalRaycast') is True
                      and facts.get('sneakState') is True, 'One genuine sneak/use input required')
            if action == 'open_journal':
                snapshot, book = facts.get('serverSnapshot', {}), facts.get('actualBook', {})
                expected = {'triedCount': 1, 'progressCount': 1, 'earnedHearts': 0, 'nextMilestone': 3,
                            'foodsToNext': 2, 'sharedMeals': 1, 'halfNutritionRemainder': nutrition % 2, 'allowFeeding': True, 'feeds': 0}
                check(all(snapshot.get(k) == v for k, v in expected.items()) and book.get('tab') == 0
                      and book.get('rowCount') == 1 and book.get('onlyTriedFood') == food and book.get('visibleItem') == food
                      and 'Tasted' in book.get('visibleSubtitle', '') and book.get('snapshotMatchesReceived') is True,
                      'Visible received Tried journal differs from server: ' + name)
            path = RUN / role / 'screenshots' / filename
            if not check(path.is_file(), 'Original screenshot missing: ' + filename):
                continue
            raw = path.read_bytes()
            if not check(raw[:8] == b'\x89PNG\r\n\x1a\n' and len(raw) > 24, 'Invalid original PNG: ' + filename):
                continue
            width, height = struct.unpack('>II', raw[16:24])
            detail = next((c for c in data['client-' + role + '-result'].get('captureDetails', []) if c['filename'] == filename), {})
            captured = (bound and detail.get('commandId') == s.get('command_id') and detail.get('framebufferWidth') == width
                        and detail.get('framebufferHeight') == height and detail.get('worldOpened') is True
                        and detail.get('networkConnected') is True and detail.get('syntheticSnapshot') is False
                        and 'capture:' + filename.removesuffix('.png') in data['runtime-' + role].get('checkpoints', []))
            check(captured, 'Original screenshot runtime binding missing: ' + filename)
            dest = OUT / 'screenshots/container-split' / filename
            dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
            manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
                **identity(dest), 'width': width, 'height': height, 'run_id': run, 'production_commit': SOURCE_COMMIT,
                'harness_commit': commit, 'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                'client_facts': facts, 'capture_details': detail})
        check(len(manifest['screenshots']) == 6, 'Six original captures required')
        manifest['container_split_result'] = {'verified': not issues, 'food': food, 'remainder': 'minecraft:bowl',
            'action': 'native sneak-right-click split meal', 'real_interactions': server.get('real_network_interactions'),
            'ordinary_intakes': server.get('ordinary_consumption_count'), 'items_consumed': 1 if not issues else None,
            'giver_food_before': 2, 'giver_food_after': 1, 'recipient_food_before_and_after': 0,
            'giver_bowls_before': 0, 'giver_bowls_after': 1, 'recipient_bowls_before_and_after': 0,
            'dropped_item_entities': 0, 'both_hunger_before': 5, 'both_hunger_after': half_hunger,
            'both_saturation_before': 0, 'both_saturation_after': min(half_hunger, half_saturation),
            'both_half_nutrition_remainder': nutrition % 2, 'both_unique_foods': 1, 'both_bonus_hearts': 0,
            'both_coop_credit': 1, 'all_other_inventory_slots_counts_components_unchanged': True}
        if not issues:
            manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 ordinary container split', '',
        f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
        f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
        f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
        '## Focused check', '', manifest['scope'],
        'Runtime identity and gameplay completion are reported separately in manifest.json. Original runtime reports remain unchanged.',
        'Read-only support inspection uses only existing vanilla foods and never invokes a consumption handler or alters food components.',
        'The native case, if supported, uses two independent connected clients, one real use-key input and actual J journals. Read-only inventory copies compare all 41 slots and components; only giver slot zero may convert one meal to its bowl.', '',
        '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    if blocked:
        lines += ['', 'No screenshot: input support audit blocked gameplay. Reason: ' + str(audit.get('reason'))]
    lines += ['', '[Support audit](results/container-support.json), [server](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
        'The manifest binds originals to the tested archive, fixture commit and run; failed or absent gameplay is not marked verified.', '',
        '## Retained evidence', '', f'[Prior originals]({PRIOR}/index.md), run {REUSE_RUN}: all 358 files retained byte-for-byte without rerunning.',
        'Headless results have no screenshot. Separate visual and failed attempts retain their original candidate/run/scope.', '',
        '## Scope limits', ''] + ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_CONTAINER_SPLIT_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if manifest['status'] != 'complete':
        for issue in issues[:20]:
            print('NOMNOM_CONTAINER_SPLIT_EVIDENCE_ISSUE ' + issue)
        if blocked:
            print('NOMNOM_CONTAINER_SPLIT_BLOCKER ' + str(audit.get('reason')))
        raise SystemExit(1)


if __name__ == '__main__':
    main()
