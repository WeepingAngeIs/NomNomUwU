#!/usr/bin/env python3
"""Collect original evidence for one recipient opt-out boundary on packaged beta.6."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from optout_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/optout-evidence'
SCENARIOS = [
    ('giver-baseline-journal', 'a', 'open_journal', '01-giver-baseline-journal.png'),
    ('recipient-baseline-journal', 'b', 'open_journal', '02-recipient-baseline-journal.png'),
    ('recipient-native-opt-out', 'b', 'toggle_feeding', '03-recipient-native-opt-out.png'),
    ('opt-out-rejects-one-meal', 'a', 'interact', '04-giver-opt-out-refusal.png'),
    ('recipient-fullness-unchanged', 'b', 'meal_state', '05-recipient-fullness-unchanged.png'),
    ('giver-journal-unchanged', 'a', 'open_journal', '06-giver-journal-unchanged.png'),
    ('recipient-journal-unchanged', 'b', 'open_journal', '07-recipient-journal-unchanged.png'),
]
AWARDS = ['nomnomuwu:' + s for s in ('feed_1', 'feed_10', 'feed_50', 'share_1', 'share_10', 'share_25')]
DENIAL = 'This player has turned receiving meals off.'


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 10, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
                'scope': 'Two real clients: recipient uses J/Tab/Enter to opt out, then giver makes one ordinary right-click bread feeding attempt. Require specific opt-out refusal and no consumption, fullness, discovery or reward changes on server and both clients.',
                'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
                'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                                      'overall_conclusion': 'success', 'rerun': False,
                                      'scope': 'Exact beta.6 successful shared meal and both journals; all nested cookbook/audio/older two-client evidence retain their original identities.'},
                'gaps': ['One ordinary feeding refusal only; no new split-meal refusal, reconnect, modded-food or repeated-input matrix.',
                         'Exact approved EMI binary/source/checksum unavailable; EMI absent.',
                         'No new normal-meal, cookbook margins/navigation or narration/audio test; prior evidence retained with original scope.',
                         'No full-pack, Windows, TEST, live or personal-PC run.']}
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
        check(record['reconciliation']['status'] == 'exact-beta6-recipient-optout-gap-confirmed', 'Reconciliation missing')
        attempt = record.get('prior_attempt', {})
        if attempt:
            manifest['prior_attempt'] = {k: v for k, v in attempt.items() if k != 'files'}
            manifest['prior_attempt']['preserved_file_count'] = len(attempt['files'])
            for name, digest in attempt['files'].items():
                source = DEST / attempt['directory'] / name
                check(source.is_file() and identity(source)['sha256'] == digest, 'Original failed-run file changed: ' + name)
                target = OUT / attempt['directory'] / name
                target.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(source, target)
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
        bound = check(valid, 'Complete packaged runtime proof missing: ' + role) and bound
    manifest['runtime_verified'] = bound
    server = data['server-result']
    check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
          and server.get('real_network_interactions') == 1 and server.get('suite') == 'exact-beta6-recipient-optout-v1',
          'Exactly two real clients and one ordinary interaction required')
    results = server.get('scenarios', [])
    check([s.get('scenario') for s in results] == [s[0] for s in SCENARIOS], 'Focused opt-out sequence incomplete')
    commands = {role: {a.get('id'): a for a in data['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
    uses = [a for role in ('a', 'b') for a in commands[role].values() if a.get('action') == 'interact']
    check(len(uses) == 1 and uses[0].get('facts', {}).get('useClicksIssued') == 1
          and uses[0].get('facts', {}).get('actualNaturalRaycast') is True
          and uses[0].get('facts', {}).get('sneakState') is False
          and uses[0].get('facts', {}).get('denialFeedback') == DENIAL, 'One genuine production opt-out refusal required')
    b_checks = data['client-b-result'].get('checks', {})
    check(all(b_checks.get(k) for k in ('feedingOptOutThroughBook', 'keyboardTabFocus', 'keyboardButtonActivation', 'journalOpenedWithJ')),
          'Recipient native book opt-out path incomplete')
    for i, (name, role, action, filename) in enumerate(SCENARIOS):
        s = next((r for r in results if r.get('scenario') == name), {})
        ack = commands[role].get(s.get('command_id'), {})
        facts = ack.get('facts', {})
        opted_out, attempted = i >= 2, i >= 3
        check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
              and s.get('real_network_interactions') == (1 if i == 3 else 0)
              and ack.get('ok') and facts.get('syntheticSnapshot') is False and facts.get('networkConnected') is True,
              'Server/client step binding incomplete: ' + name)
        for player in ('a', 'b'):
            actual = s.get(player, {})
            expected = {'hunger': 5, 'saturation': 0, 'distinct_foods': 0, 'bonus_hearts': 0, 'max_health': 20,
                        'half_nutrition_remainder': 0, 'meals_shared': 0, 'meals_fed': 0, 'feedings_received': 0,
                        'shares_received': 0, 'progress_offset': 0, 'granted_hearts': 0, 'tried_food_ids': [],
                        'bread_items': 2 if player == 'a' else 0, 'receiving_meals': player == 'a' or not opted_out,
                        'earned_awards': [], 'earned_milestones': [], 'experience_level': 0, 'experience_total': 0,
                        'experience_progress': 0}
            check(all(actual.get(k) == v for k, v in expected.items()), 'Authoritative state changed: ' + name + '/' + player)
            advances = actual.get('meal_advancements', [])
            check([a.get('id') for a in advances] == AWARDS
                  and all(a.get('completedCriteria') == [] and a.get('done') is False for a in advances),
                  'Production meal advancement state changed: ' + name + '/' + player)
        check(facts.get('localMealState') == {'hunger': 5, 'saturation': 0, 'maxHealth': 20, 'breadItems': 2 if role == 'a' else 0},
              'Client nutrition/inventory differs from server: ' + name)
        check(facts.get('rewardState') == {'completedNomAdvancements': [], 'rewardMessages': 0,
                                          'denialMessages': 1 if attempted and role == 'a' else 0, 'usingItem': False,
                                          'experienceLevel': 0, 'experienceTotal': 0, 'experienceProgress': 0},
              'Client reward state or refusal observation differs: ' + name)
        if action in ('open_journal', 'toggle_feeding'):
            snapshot, book = facts.get('serverSnapshot', {}), facts.get('actualBook', {})
            allowed = role == 'a' or not opted_out
            wanted = {'triedCount': 0, 'progressCount': 0, 'earnedHearts': 0, 'nextMilestone': 3, 'foodsToNext': 3,
                      'sharedMeals': 0, 'halfNutritionRemainder': 0, 'allowFeeding': allowed, 'feeds': 0}
            check(all(snapshot.get(k) == v for k, v in wanted.items()) and book.get('tab') == (3 if i == 2 else 0)
                  and book.get('rowCount') == (10 if i == 2 else 0) and book.get('triedFoodIds') == [] and book.get('snapshotMatchesReceived') is True
                  and book.get('acceptFoodLabel') == 'Accept food: ' + ('ON' if allowed else 'OFF'),
                  'Actual received book differs from unchanged authoritative progress: ' + name)
            if i == 2:
                check(facts.get('serverAcknowledgedAllowFeeding') is False, 'Opt-out acknowledgement missing before attempt')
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
        dest = OUT / 'screenshots/recipient-optout' / filename
        dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
        manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
                                        **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                        'production_commit': SOURCE_COMMIT, 'harness_commit': commit,
                                        'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                                        'client_facts': facts, 'capture_details': detail})
    manifest['optout_result'] = {'verified': not issues, 'food': 'minecraft:bread', 'action': 'ordinary feeding, not split meal',
                                 'recipient_preference': 'ON to OFF through native book; remains OFF on reopening',
                                 'specific_feedback': DENIAL, 'real_use_interactions': 1, 'items_consumed': 0,
                                 'both_players': {'hunger_before_and_after': 5, 'saturation_before_and_after': 0,
                                                  'tried_foods': 0, 'heart_progress': '0 of 3', 'bonus_hearts': 0,
                                                  'co_op_credits': 0, 'completed_meal_advancements': 0,
                                                  'reward_notifications': 0, 'experience': 0}}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 recipient opt-out evidence', '',
             f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
             f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
             f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
             '## Focused boundary', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS in all three packaged-JAR processes.',
             'Fresh non-op Survival players each start at hunger 5, saturation 0, no tasted foods, hearts, XP or meal rewards. Giver holds two bread; recipient none.',
             'Recipient uses the ordinary book controls to turn Accept food OFF. One normal right-click attempt receives: ' + DENIAL,
             'Both inventories and nutrition remain unchanged. Both received Tried pages remain empty at 0/3 first-heart progress; the recipient control remains OFF after reopening.',
             'Server records all six meal advancements with zero completed criteria. Both actual client advancement maps and observed reward notifications remain empty; no fallback self-eating.',
             'Read-only observations only after disposable setup: no direct meal-handler invocation, fake player, synthesized snapshot, reward injection or production change.', '',
             '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Server observations](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
              'Runtime proofs, native input acknowledgements and original screenshot hashes are in results/ and manifest.json.', '',
              '## Retained evidence', '',
              f'[Complete original successful beta.6 meal bundle]({PRIOR}/index.md), run {REUSE_RUN}, retained byte-for-byte without rerunning.',
              'Older opt-out checks used beta.3/beta.4; their original run/JAR identities remain explicit. Nested cookbook, audio and headless evidence is unchanged.',
              'First attempt 46991035903 stopped before any meal at a fixture assertion: Together legitimately contains ten help/achievement rows, while Tried is empty.',
              'Its original incomplete manifest, results and two baseline captures are retained under fixture-assertion-failure/. The shared green subtree is stored once at ../prior-beta6-meal-share relative to that folder.',
              'This continuation changes only that fixture row expectation. No production bytes or gameplay rules changed.',
              'Historical headless checks have results but no screenshots; separate visual demos retain their original scope.', '', '## Scope limits', '']
    lines += ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_OPTOUT_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
