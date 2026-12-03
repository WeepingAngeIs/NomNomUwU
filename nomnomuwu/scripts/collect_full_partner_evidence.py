#!/usr/bin/env python3
"""Original evidence for one exact-beta.6 split refusal with a full consenting partner."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from collect_restart_evidence import valid_runtime
from full_partner_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/full-partner-evidence'
SUITE = 'exact-beta6-full-partner-refusal-v1'
DENIAL = 'Both players need room for half a meal.'
SCENARIOS = [
    ('hungry-giver-baseline', 'a', 'meal_state', '01-hungry-giver-baseline.png'),
    ('full-recipient-baseline', 'b', 'meal_state', '02-full-recipient-baseline.png'),
    ('full-partner-rejects-one-split-meal', 'a', 'interact', '03-full-partner-split-refusal.png'),
    ('full-recipient-state-unchanged', 'b', 'meal_state', '04-full-recipient-unchanged.png'),
    ('hungry-giver-journal-unchanged', 'a', 'open_journal', '05-giver-journal-unchanged.png'),
    ('full-recipient-journal-unchanged', 'b', 'open_journal', '06-recipient-journal-unchanged.png'),
]
AWARDS = ['nomnomuwu:' + s for s in ('feed_1', 'feed_10', 'feed_50', 'share_1', 'share_10', 'share_25')]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 14, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
        'repository': REPO, 'run_id': run, 'harness_commit': commit,
        'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
        'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
        'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
        'scope': 'One native sneak-right-click Bread split attempt: hungry giver, full recipient, both accepting food. Require the production fullness refusal and unchanged full inventories, nutrition, discovery, hearts and co-op rewards on server and both genuine clients.',
        'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
        'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                              'overall_conclusion': 'success', 'rerun': False,
                              'scope': 'Complete original exact beta.6 clean-restart bundle, including all earlier evidence and correctly labeled historical attempts.'},
        'gaps': ['Only one full-recipient ordinary split-meal refusal, not a general eligibility or full-pack compatibility matrix.',
                 'No successful meal, opt-out, milestone, restart, cookbook navigation or narration rerun; prior originals retain their run and scope.',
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
        check(len(record.get('prior_files', {})) == 341, 'Complete prior 341-file evidence required')
        check(record.get('reconciliation', {}).get('status') == 'exact-beta6-full-partner-gap-confirmed', 'Reconciliation missing')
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
    fixture_ids = []
    for role in ('server', 'a', 'b'):
        p = data['runtime-' + role]
        # No restart phase for this ordinary one-launch connected fixture.
        bound = check(valid_runtime(p, None, role, run, commit), 'Packaged runtime proof missing: ' + role) and bound
        fixture_ids.append(p.get('fixture_jar', {}))
    check(all(p and p == fixture_ids[0] for p in fixture_ids), 'Same packaged companion required in all processes')
    manifest['runtime_verified'] = bound
    server = data['server-result']
    check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
          and server.get('suite') == SUITE and server.get('real_network_interactions') == 1
          and server.get('ordinary_consumption_count') == 0, 'Exactly one real split attempt and zero food intakes required')
    attempt = server.get('full_partner_attempt', {})
    check(attempt == {'sharingRequested': True, 'giverNeedsFood': True, 'recipientNeedsFood': False,
                      'recipientCanEatBread': False, 'bothAcceptFood': True, 'interactionClaimedByProduction': True},
          'Authoritative canceled full-partner split interaction missing')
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
        attempted = i >= 2
        check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
              and s.get('real_network_interactions') == (1 if i == 2 else 0)
              and ack.get('ok') and facts.get('syntheticSnapshot') is False
              and facts.get('worldOpened') is True and facts.get('networkConnected') is True,
              'Actual server/client step binding missing: ' + name)
        for who in ('a', 'b'):
            state = s.get(who, {})
            expected = {'hunger': 5 if who == 'a' else 20, 'saturation': 0, 'distinct_foods': 0,
                'bonus_hearts': 0, 'max_health': 20, 'half_nutrition_remainder': 0,
                'meals_shared': 0, 'meals_fed': 0, 'feedings_received': 0, 'shares_received': 0,
                'progress_offset': 0, 'granted_hearts': 0, 'tried_food_ids': [],
                'bread_items': 2 if who == 'a' else 0, 'receiving_meals': True,
                'earned_awards': [], 'earned_milestones': [], 'experience_level': 0,
                'experience_total': 0, 'experience_progress': 0}
            check(all(state.get(k) == v for k, v in expected.items()), 'Authoritative state changed: ' + name + '/' + who)
            check(results and state == results[0].get(who), 'Complete server baseline differs: ' + name + '/' + who)
            inventory = state.get('full_inventory', {})
            check(inventory == {'totalSlots': 41, 'allSlotsCountsAndComponentsUnchanged': True,
                                'nonEmptySlots': [{'slot': 0, 'item': 'minecraft:bread', 'count': 2}] if who == 'a' else []},
                  'Full inventory slots/counts/components not conserved: ' + name + '/' + who)
            advances = state.get('meal_advancements', [])
            check([a.get('id') for a in advances] == AWARDS
                  and all(a.get('completedCriteria') == [] and a.get('done') is False for a in advances),
                  'Co-op advancement state changed: ' + name + '/' + who)
        state = s.get(role, {})
        check(facts.get('localMealState') == {'hunger': 5 if role == 'a' else 20, 'saturation': 0,
                                             'maxHealth': 20, 'breadItems': 2 if role == 'a' else 0}
              and facts.get('fullInventory') == state.get('full_inventory') and facts.get('everUsingItem') is False,
              'Client inventory/nutrition or fallback self-eating mismatch: ' + name)
        check(facts.get('rewardState') == {'completedNomAdvancements': [], 'rewardMessages': 0,
              'denialMessages': 1 if attempted and role == 'a' else 0, 'usingItem': False,
              'experienceLevel': 0, 'experienceTotal': 0, 'experienceProgress': 0},
              'Client reward or refusal observation differs: ' + name)
        if action == 'interact':
            check(facts.get('useClicksIssued') == 1 and facts.get('actualNaturalRaycast') is True
                  and facts.get('sneakState') is True and facts.get('denialFeedback') == DENIAL,
                  'One genuine sneak/use refusal required')
        if action == 'open_journal':
            snapshot, book = facts.get('serverSnapshot', {}), facts.get('actualBook', {})
            expected = {'triedCount': 0, 'progressCount': 0, 'earnedHearts': 0, 'nextMilestone': 3,
                        'foodsToNext': 3, 'sharedMeals': 0, 'halfNutritionRemainder': 0, 'allowFeeding': True, 'feeds': 0}
            check(all(snapshot.get(k) == v for k, v in expected.items()) and book.get('tab') == 0
                  and book.get('rowCount') == 0 and book.get('triedFoodIds') == []
                  and book.get('snapshotMatchesReceived') is True and book.get('acceptFoodLabel') == 'Accept food: ON',
                  'Visible received journal differs from server: ' + name)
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
        dest = OUT / 'screenshots/full-partner-refusal' / filename
        dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
        manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
            **identity(dest), 'width': width, 'height': height, 'run_id': run, 'production_commit': SOURCE_COMMIT,
            'harness_commit': commit, 'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
            'client_facts': facts, 'capture_details': detail})
    check(len(manifest['screenshots']) == 6, 'Six original captures required')
    manifest['full_partner_result'] = {'verified': not issues, 'food': 'minecraft:bread', 'action': 'native sneak-right-click split meal',
        'specific_feedback': DENIAL, 'real_interactions': 1, 'ordinary_intakes': 0, 'items_consumed': 0,
        'giver_hunger_before_and_after': 5, 'recipient_hunger_before_and_after': 20, 'saturation_both': 0,
        'giver_bread_before_and_after': 2, 'recipient_inventory_before_and_after': 'empty',
        'all_inventory_slots_counts_components_unchanged': True, 'both_accept_food': True,
        'both_unique_foods': 0, 'both_bonus_hearts': 0, 'both_coop_credit': 0, 'reward_notifications': 0}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 full-partner split refusal', '',
        f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
        f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
        f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
        '## Focused boundary', '', manifest['scope'],
        'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS verified in all three actual packaged-JAR processes.',
        'Fresh non-op Survival giver holds two Bread with hunger 5 and saturation 0. Recipient has an empty inventory, hunger 20 and saturation 0. Both accept food. The native sneak/use input naturally raycasts the nearby partner once.',
        'The actual server interaction is canceled by production. Its observed state confirms sharing requested, giver hungry, recipient full, and both accepting food. The actual client receives: ' + DENIAL,
        'Read-only ItemStack copies/matches verify all 41 inventory slots, counts and components on server and both clients. No inventory or player progress is injected after initial disposable setup. Hunger, saturation, half-nutrition remainder, discovery, hearts, XP and cooperative awards remain unchanged.',
        'There are zero completed self-eating events and neither client observes fallback item use. Both actual J journals remain empty at 0/3 with Accept food ON. No production handler is invoked by the fixture.', '',
        '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Server observations](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
        'Complete runtime proofs, native input acknowledgements and original screenshot hashes are in results/ and manifest.json.', '',
        '## Retained evidence', '',
        f'[Complete prior evidence]({PRIOR}/index.md), run {REUSE_RUN}: all 341 original files retained byte-for-byte without rerunning their cases.',
        'Nested headless checks have results but no screenshots. Separate visual evidence and failed attempts retain their original status, candidate, run and scope.', '',
        '## Scope limits', ''] + ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_FULL_PARTNER_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        for issue in issues[:20]:
            print('NOMNOM_FULL_PARTNER_EVIDENCE_ISSUE ' + issue)
        raise SystemExit(1)


if __name__ == '__main__':
    main()
