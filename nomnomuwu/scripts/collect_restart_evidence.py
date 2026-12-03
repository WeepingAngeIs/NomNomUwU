#!/usr/bin/env python3
"""Bind a real clean restart and original journal/health captures to exact beta.6."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from restart_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/restart-evidence'
SUITE = 'exact-beta6-clean-restart-v1'
FOODS = ['minecraft:bread', 'minecraft:apple', 'minecraft:carrot']
# name, role, action, original capture, completed intakes in this process, eater hunger, unique, hearts
SCENARIOS = {
    'seed': [
        ('seed-ordinary-bread', 'a', 'eat_food', None, 1, 6, 1, 0),
        ('seed-ordinary-apple', 'a', 'eat_food', None, 2, 10, 2, 0),
        ('seed-ordinary-carrot', 'a', 'eat_food', None, 3, 13, 3, 1),
        ('earned-heart-before-normal-stop', 'a', 'open_journal', '01-earned-heart-before-stop.png', 3, 13, 3, 1),
    ],
    'restored': [
        ('restored-journal-before-intake', 'a', 'open_journal', '02-restored-journal.png', 0, 13, 3, 1),
        ('restored-health-before-intake', 'a', 'restart_health', '03-restored-health.png', 0, 13, 3, 1),
        ('restored-previous-food-no-second-award', 'a', 'eat_food', '04-restored-repeated-bread.png', 1, 18, 3, 1),
        ('restored-journal-after-repeat', 'a', 'open_journal', '05-restored-journal-after-repeat.png', 1, 18, 3, 1),
        ('restored-observer-unchanged', 'b', 'open_journal', '06-restored-observer-unchanged.png', 1, 18, 3, 1),
    ],
}


def valid_runtime(p, phase, role, run, commit):
    mod = p.get('mod', {})
    origins = p.get('origin', {}).get('code_sources', [])
    return (p.get('complete') and p.get('role') == role and p.get('restart_phase') == phase
            and p.get('origin', {}).get('kind') == 'packaged-jar'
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


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 13, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
        'repository': REPO, 'run_id': run, 'harness_commit': commit,
        'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
        'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
        'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
        'scope': 'One normal dedicated-server restart preserves the first ordinary unique-food heart in this run\'s newly created save. Same identities, restored journal and max health, followed by one saved repeated Bread with no second award. Only three required seed intakes; no rule/reward/UI change.',
        'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
        'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                              'overall_conclusion': 'success', 'rerun': False,
                              'scope': 'Complete original exact beta.6 milestone bundle with nested meal, opt-out, reconnect, cookbook and historical evidence.'},
        'gaps': ['One normal stop/reopen of the newly created disposable save, not crash recovery, death/respawn or historical-world migration.',
                 'Only the unchanged first default milestone; no full-pack adaptive balance coverage.',
                 'No meal-sharing, refusal, recipient reconnect, cookbook layout/navigation or audio rerun; prior originals retain their own scope.',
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
        check(len(record.get('prior_files', {})) == 316, 'Complete prior 316-file evidence required')
        check(record.get('reconciliation', {}).get('status') == 'exact-beta6-clean-restart-gap-confirmed', 'Reconciliation missing')
    else:
        issues.append('Verified input provenance unavailable')
    check((DEST / JAR).is_file() and identity(DEST / JAR) == {'bytes': BYTES, 'sha256': SHA}, 'Reused production archive differs')
    supervisor = read(SHARED / 'supervisor-result.json') or {}
    if supervisor:
        write(OUT / 'results/supervisor-result.json', supervisor)
    diagnostics = read(SHARED / 'selected-diagnostics.json') or {}
    write(OUT / 'results/selected-diagnostics.json', diagnostics)
    check(supervisor.get('status') == 'passed' and supervisor.get('production_rebuilt') is False
          and supervisor.get('production_bytes_unchanged_after_run') and supervisor.get('tested_jar_sha256') == SHA
          and supervisor.get('started_roles') == ['seed-server', 'seed-a', 'seed-b', 'restored-server', 'restored-a', 'restored-b']
          and supervisor.get('completed_restarts') == 1 and supervisor.get('same_world_directory')
          and supervisor.get('new_server_process') and supervisor.get('saved_production_and_player_files_present')
          and supervisor.get('save_bytes_unchanged_before_reopen') and supervisor.get('saved_player_data_exported') is False
          and supervisor.get('game_processes_alive_before_cleanup') == [], 'Normal same-save restart supervisor proof missing')
    bound, data = True, {}
    fixture_identities = []
    for phase, cases in SCENARIOS.items():
        d = {}
        data[phase] = d
        for name in ('server-result', 'client-a-result', 'client-b-result', 'runtime-server', 'runtime-a',
                     'runtime-b', 'server-stopped', 'failure-a', 'failure-b'):
            d[name] = read(SHARED / phase / (name + '.json')) or {}
            if d[name]:
                write(OUT / 'results' / phase / (name + '.json'), d[name])
        for name in ('server-result', 'client-a-result', 'client-b-result'):
            check(d[name].get('status') == 'passed' and d[name].get('suite') == SUITE
                  and d[name].get('restart_phase') == phase, 'Successful phase/role binding missing: ' + phase + '/' + name)
        summary = supervisor.get('phases', {}).get(phase, {})
        stopped = d['server-stopped']
        check(summary.get('status') == 'passed' and summary.get('normal_stop') and summary.get('server_stopped_event')
              and summary.get('game_exit_codes') == {'server': 0, 'a': 0, 'b': 0}
              and summary.get('forced_game_termination') is False
              and stopped.get('normal_stop_requested') and stopped.get('server_stopped_event')
              and stopped.get('scenario_complete') and stopped.get('restart_phase') == phase
              and stopped.get('entry_point') == 'vanilla stop command', 'Normal game shutdown missing: ' + phase)
        phase_bound = True
        for role in ('server', 'a', 'b'):
            p = d['runtime-' + role]
            phase_bound = check(valid_runtime(p, phase, role, run, commit), 'Packaged runtime proof missing: ' + phase + '/' + role) and phase_bound
            fixture_identities.append(p.get('fixture_jar', {}))
        bound = phase_bound and bound
        server = d['server-result']
        check(server.get('clients') == 2 and server.get('transport') == 'real-tcp-loopback'
              and server.get('real_network_interactions') == 0, 'Two genuine clients and zero feeding attempts required: ' + phase)
        order = FOODS if phase == 'seed' else [FOODS[0]]
        events = server.get('ordinary_consumptions', [])
        check(server.get('ordinary_consumption_count') == len(order) and [e.get('item') for e in events] == order
              and all(e.get('role') == 'a' and e.get('event') == 'LivingEntityUseItemEvent.Finish' for e in events),
              'Required seed/repeat consumption sequence differs: ' + phase)
        restart = server.get('restart', {})
        check(restart.get('phase') == phase and restart.get('production_progress_injected') is False,
              'Read-only restart state proof missing: ' + phase)
        if phase == 'restored':
            check(all(restart.get(k) is True for k in ('saved_progress_loaded_before_login', 'same_player_identities',
                                                      'same_world_seed', 'fresh_setup_skipped')),
                  'Saved progress was not proven before login with matching identities/world')
        settings = server.get('unchanged_production_settings', {})
        check(settings.get('firstMilestone') == 3 and settings.get('heartsPerMilestone') == 1
              and settings.get('explicitMilestones') == [] and settings.get('laterPercentages') == [10, 20, 35, 50, 70, 90],
              'Existing milestone/reward values required: ' + phase)
        results = server.get('scenarios', [])
        check([s.get('scenario') for s in results] == [s[0] for s in cases], 'Focused sequence incomplete: ' + phase)
        commands = {role: {a.get('id'): a for a in d['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
        for role in ('a', 'b'):
            check([a.get('action') for a in commands[role].values()] == [s[2] for s in cases if s[1] == role] + ['finish'],
                  'Unexpected client input sequence: ' + phase + '/' + role)
        check(d['client-a-result'].get('checks', {}).get('ordinaryEatingThroughUseKey')
              and d['client-a-result'].get('checks', {}).get('journalOpenedWithJ'), 'Native eating and journal path missing: ' + phase)
        for name, role, action, filename, eaten, hunger, unique, hearts in cases:
            s = next((r for r in results if r.get('scenario') == name), {})
            ack = commands[role].get(s.get('command_id'), {}); facts = ack.get('facts', {})
            check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
                  and s.get('real_network_interactions') == 0 and ack.get('ok')
                  and facts.get('syntheticSnapshot') is False and facts.get('networkConnected') is True
                  and facts.get('worldOpened') is True, 'Actual server/client step binding missing: ' + name)
            food_inventory = dict(zip(FOODS, ([2 - int(eaten >= 1), 1 - int(eaten >= 2), 1 - int(eaten >= 3)]
                                             if phase == 'seed' else [1 - eaten, 0, 0])))
            tried = set(FOODS[:eaten]) if phase == 'seed' else set(FOODS)
            for who in ('a', 'b'):
                state = s.get(who, {}); awarded = hearts if who == 'a' else 0; count = unique if who == 'a' else 0
                expected = {'hunger': hunger if who == 'a' else 5, 'distinct_foods': count, 'bonus_hearts': awarded,
                    'earned_hearts': awarded, 'max_health': 20 + 2 * awarded, 'health': 20, 'max_health_base': 20,
                    'progress_offset': 0, 'granted_hearts': 0, 'meals_shared': 0, 'meals_fed': 0,
                    'shares_received': 0, 'feedings_received': 0, 'half_nutrition_remainder': 0,
                    'earned_milestones': ['milestone:0'] if awarded else [], 'earned_awards': [],
                    'food_hearts_modifier_present': bool(awarded), 'food_hearts_modifier_amount': 2 * awarded,
                    'food_hearts_modifier_operation': 'ADD_VALUE' if awarded else 'none', 'survival': True, 'operator': False}
                check(all(state.get(k) == v for k, v in expected.items()), 'Authoritative progress/health differs: ' + name + '/' + who)
                check(set(state.get('tried_food_ids', [])) == (tried if who == 'a' else set())
                      and state.get('food_inventory') == (food_inventory if who == 'a' else dict.fromkeys(FOODS, 0)),
                      'Authoritative discoveries/inventory differ: ' + name + '/' + who)
            state = s.get(role, {}); local = facts.get('localMealState', {}); snapshot = facts.get('serverSnapshot', {})
            wanted_hearts, wanted_unique = (hearts, unique) if role == 'a' else (0, 0)
            messages = wanted_hearts if phase == 'seed' else 0
            next_threshold = 5 if wanted_hearts else 3
            check(local.get('hunger') == state.get('hunger') and local.get('saturation') == state.get('saturation')
                  and local.get('health') == 20 and local.get('maxHealth') == 20 + 2 * wanted_hearts
                  and local.get('foodInventory') == state.get('food_inventory') and facts.get('milestoneRewardMessages') == messages,
                  'Visible-client health/inventory/reward differs: ' + name)
            expected = {'triedCount': wanted_unique, 'progressCount': wanted_unique, 'earnedHearts': wanted_hearts,
                        'nextMilestone': next_threshold, 'foodsToNext': next_threshold - wanted_unique,
                        'feeds': 0, 'sharedMeals': 0, 'halfNutritionRemainder': 0}
            check(all(snapshot.get(k) == v for k, v in expected.items()), 'Received journal disagrees with server: ' + name)
            if messages:
                check(facts.get('documentedMilestoneMessage') is True
                      and facts.get('milestoneRewardText') == 'NomNomUwU: 1 food milestone reached! +1 permanent heart.',
                      'Original earned notification missing: ' + name)
            elif phase == 'restored':
                check(facts.get('documentedMilestoneMessage') is False, 'Milestone notification replayed after restart: ' + name)
            if action == 'eat_food':
                check(facts.get('ordinaryUseKey') and facts.get('observedUsingItem') and facts.get('naturalRaycastNotEntity')
                      and facts.get('useActivations') == 1 and facts.get('afterCount') == facts.get('beforeCount', -10) - 1
                      and facts.get('item') == order[eaten - 1], 'One native ordinary intake not established: ' + name)
            elif action == 'open_journal':
                book = facts.get('actualBook', {})
                check(book.get('tab') == 0 and book.get('rowCount') == wanted_unique and book.get('snapshotMatchesReceived')
                      and set(book.get('triedFoodIds', [])) == set(state.get('tried_food_ids', []))
                      and len(book.get('visibleRows', [])) == wanted_unique
                      and all('Tasted' in row.get('subtitle', '') for row in book.get('visibleRows', [])),
                      'Actual visible Tried rows disagree with server: ' + name)
            else:
                check(facts.get('quietHudTicks', 0) >= 240, 'Health HUD was not allowed to settle')
            if filename is None:
                continue
            path = RUN / role / 'screenshots' / filename
            if not check(path.is_file(), 'Original screenshot missing: ' + filename):
                continue
            raw = path.read_bytes()
            if not check(raw[:8] == b'\x89PNG\r\n\x1a\n' and len(raw) > 24, 'Invalid original PNG: ' + filename):
                continue
            width, height = struct.unpack('>II', raw[16:24])
            detail = next((c for c in d['client-' + role + '-result'].get('captureDetails', []) if c['filename'] == filename), {})
            captured = (phase_bound and detail.get('commandId') == s.get('command_id') and detail.get('framebufferWidth') == width
                        and detail.get('framebufferHeight') == height and detail.get('worldOpened') is True
                        and detail.get('networkConnected') is True and detail.get('syntheticSnapshot') is False
                        and 'capture:' + filename.removesuffix('.png') in d['runtime-' + role].get('checkpoints', []))
            check(captured, 'Original screenshot runtime binding missing: ' + filename)
            dest = OUT / 'screenshots/clean-restart' / filename
            dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
            manifest['screenshots'].append({'scenario': name, 'phase': phase, 'role': role, 'file': str(dest.relative_to(OUT)),
                **identity(dest), 'width': width, 'height': height, 'run_id': run, 'production_commit': SOURCE_COMMIT,
                'harness_commit': commit, 'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                'client_facts': facts, 'capture_details': detail})
    check(all(f and f == fixture_identities[0] for f in fixture_identities) and len(fixture_identities) == 6,
          'Both launches must use the identical packaged fixture companion')
    manifest['runtime_verified'] = bound
    seed = data['seed']['server-result'].get('scenarios', [])
    restored = data['restored']['server-result'].get('scenarios', [])
    check(seed and restored and all(seed[-1].get(role) == restored[0].get(role) for role in ('a', 'b')),
          'Actual pre-stop and restored player state differs')
    check(data['seed']['server-result'].get('unchanged_production_settings')
          == data['restored']['server-result'].get('unchanged_production_settings'), 'Settings changed across restart')
    check(len(manifest['screenshots']) == 6, 'All six original captures required')
    manifest['restart_result'] = {'verified': not issues, 'normal_restarts': 1, 'seed_intakes': 3, 'repeat_intakes': 1,
        'same_save_and_player_identities': data['restored']['server-result'].get('restart', {}),
        'unique_foods_before_and_after': 3, 'earned_hearts_before_and_after': 1, 'max_health_before_and_after': 22,
        'single_modifier_amount': 2, 'post_restart_reward_notifications': 0,
        'final_milestone_keys': restored[-1].get('a', {}).get('earned_milestones', []) if restored else [],
        'current_health': 20, 'extra_max_health_heart_initially_empty': True}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 clean-restart evidence', '',
        f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
        f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
        f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
        '## Focused boundary', '', manifest['scope'],
        'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS in six actual packaged-JAR processes, across two sequential launches.',
        'Fresh non-op Survival client A receives two Bread, one Apple and one Carrot, hunger 1 and no progression. Native hotbar/use-key intake seeds exactly three unique foods and the default +1 permanent heart. No progression or reward setter is called.',
        'Both clients finish normally. The server executes vanilla stop, emits ServerStoppedEvent and exits with code 0. Saved production data and both player files must exist. Their internal byte checks remain identical until reopening; neither files nor identities are exported.',
        'A new dedicated-server process opens the same save. Saved production progress must load before either player logs in. Both original player identities, all settings, health, food inventory and progression must match without running fresh-world/player setup.',
        'The actual J journal retains three Tried foods, +1 bonus heart and 3/5 progress. Max health stays 22, with current health 20: the additional maximum-health heart is empty. A 240-tick settling period precedes the restored HUD capture.',
        'One native saved Bread intake changes hunger 13 to 18 and Bread count 1 to 0. Unique foods remain 3, milestone:0 remains the single key and one +2 max-health modifier remains. No new milestone notification occurs anywhere after reopening. The connected observer receives no progression.', '',
        '| Scenario | Phase / client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['phase']} / {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Normal-stop/reopen supervisor](results/supervisor-result.json), [seed server](results/seed/server-result.json), [restored server](results/restored/server-result.json).',
        'All six runtime proofs, input acknowledgements, server events and original PNG hashes are in results/ and manifest.json.',
        'The three necessary seed intakes have native-input/server results without separate intake screenshots; the earned pre-stop journal is captured. No screenshot is presented as proof of a headless result.', '',
        '## Retained evidence', '',
        f'[Complete prior evidence]({PRIOR}/index.md), run {REUSE_RUN}: all 316 original files retained byte-for-byte without rerunning their cases.',
        'Nested milestone, meal, opt-out, reconnect, cookbook, narration, headless and failed attempts retain their original run/JAR identity, status and scope.', '',
        '## Scope limits', ''] + ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_RESTART_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        for issue in issues[:20]:
            print('NOMNOM_RESTART_EVIDENCE_ISSUE ' + issue)
        raise SystemExit(1)


if __name__ == '__main__':
    main()
