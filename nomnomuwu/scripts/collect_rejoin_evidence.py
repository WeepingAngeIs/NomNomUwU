#!/usr/bin/env python3
"""Collect original exact-beta.6 native recipient disconnect/rejoin evidence only."""
import os
from pathlib import Path
import shutil
import struct
from collect_meal_share_evidence import read, identity, write
from rejoin_inputs import DEST, REPO, SOURCE_RUN, SOURCE_COMMIT, REUSE_RUN, REUSE_COMMIT, JAR, SHA, BYTES, PRIOR

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-connected'
SHARED = RUN / 'shared'
OUT = ROOT / 'build/rejoin-evidence'
SCENARIOS = [
    ('recipient-native-opt-out', 'b', 'toggle_feeding', '01-recipient-opt-out-before-disconnect.png'),
    ('recipient-native-disconnect', 'b', 'native_disconnect', '02-recipient-disconnected-menu.png'),
    ('observer-confirms-disconnect', 'a', 'observe_presence', '03-observer-recipient-disconnected.png'),
    ('recipient-native-rejoin', 'b', 'native_rejoin', '04-recipient-rejoined-opt-out.png'),
    ('observer-confirms-rejoin', 'a', 'observe_presence', '05-observer-recipient-returned.png'),
]
SUITE = 'exact-beta6-recipient-rejoin-v1'


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    run, commit = os.environ['GITHUB_RUN_ID'], os.environ['GITHUB_SHA']
    issues = []
    def check(ok, message):
        if not ok:
            issues.append(message)
        return bool(ok)
    record = read(DEST / 'input-provenance.json') or {}
    manifest = {'schema_version': 11, 'artifact': 'NomNomUwU-evidence', 'status': 'incomplete',
                'repository': REPO, 'run_id': run, 'harness_commit': commit,
                'run_url': f'https://github.com/{REPO}/actions/runs/{run}',
                'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN)},
                'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA, 'rebuilt': False},
                'scope': 'Two real connected clients: recipient opts out in the native book, uses native Disconnect, then native Direct Connection/Join Server with the same disposable identity. Require a new TCP login and fresh OFF snapshot/book agreeing with the server. Observer stays connected; no meals.',
                'screenshots': [], 'issues': issues, 'reconciliation': record.get('reconciliation', {}),
                'retained_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT,
                                      'overall_conclusion': 'success', 'rerun': False,
                                      'scope': 'Complete original beta.6 ordinary opt-out refusal bundle, including earlier meal/cookbook and historical evidence with original identities.'},
                'gaps': ['One normal same-identity reconnect in the same running dedicated server; no server restart, crash recovery or different-identity test.',
                         'No meal/refusal matrix, cookbook layout/navigation or audio rerun; earlier evidence retains its original scope.',
                         'Exact approved EMI binary/source/checksum unavailable; EMI absent.',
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
        check(len(record['prior_files']) == 256, 'Complete prior 256-file evidence required')
        check(record['reconciliation']['status'] == 'exact-beta6-recipient-rejoin-gap-confirmed', 'Reconciliation missing')
        for attempt_key in ('prior_attempt', 'menu_observation_attempt'):
            attempt = record.get(attempt_key, {})
            if not attempt:
                issues.append('Original failed attempt missing: ' + attempt_key)
                continue
            manifest[attempt_key] = {k: v for k, v in attempt.items() if k != 'files'}
            manifest[attempt_key]['preserved_file_count'] = len(attempt['files'])
            for name, digest in attempt['files'].items():
                source = DEST / attempt['directory'] / name
                check(source.is_file() and identity(source)['sha256'] == digest, 'First rejoin attempt changed: ' + name)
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
          'Exactly two real client roles and zero meal interactions required')
    results = server.get('scenarios', [])
    check([s.get('scenario') for s in results] == [s[0] for s in SCENARIOS], 'Focused rejoin sequence incomplete')
    commands = {role: {a.get('id'): a for a in data['client-' + role + '-result'].get('commands', [])} for role in ('a', 'b')}
    check([a.get('action') for a in commands['b'].values()] == ['toggle_feeding', 'native_disconnect', 'native_rejoin', 'finish']
          and [a.get('action') for a in commands['a'].values()] == ['observe_presence', 'observe_presence', 'finish'],
          'Only the scoped native connection sequence is permitted')
    b_checks = data['client-b-result'].get('checks', {})
    a_checks = data['client-a-result'].get('checks', {})
    check(all(b_checks.get(k) for k in ('feedingOptOutThroughBook', 'keyboardTabFocus', 'keyboardButtonActivation',
                                      'nativeDisconnectControl', 'nativeJoinServerControl', 'freshRejoinedBookMatchesServer')),
          'Recipient native opt-out/disconnect/rejoin controls incomplete')
    check(a_checks.get('recipientDepartureObserved') and a_checks.get('recipientReturnObserved'),
          'Continuously connected observer did not confirm both transitions')
    for i, (name, role, action, filename) in enumerate(SCENARIOS):
        s = next((r for r in results if r.get('scenario') == name), {})
        ack = commands[role].get(s.get('command_id'), {})
        facts = ack.get('facts', {})
        connected = i != 1
        check(s.get('status') == 'passed' and s.get('action') == action and s.get('client_role') == role
              and s.get('real_network_interactions') == 0 and ack.get('ok')
              and facts.get('syntheticSnapshot') is False and facts.get('networkConnected') is connected
              and facts.get('worldOpened') is connected, 'Server/client step binding incomplete: ' + name)
        expected_connection = {'connected_clients': 1 if i in (1, 2) else 2,
                               'recipient_connected': i not in (1, 2), 'recipient_departures': 0 if i == 0 else 1,
                               'recipient_rejoins': 1 if i >= 3 else 0, 'recipient_same_identity': True,
                               'recipient_new_player': i >= 3, 'recipient_new_connection': i >= 3,
                               'observer_connection_unchanged': True, 'receiving_meals': False}
        check(s.get('rejoin') == expected_connection, 'Server connection/identity/preference observation differs: ' + name)
        check(s.get('a', {}).get('receiving_meals') is True and s.get('b', {}).get('receiving_meals') is False,
              'Recipient-only OFF preference not retained: ' + name)
        if connected:
            check(facts.get('localMealState') == {'hunger': 5, 'saturation': 0, 'maxHealth': 20, 'breadItems': 2 if role == 'a' else 0},
                  'Incidental client state changed: ' + name)
        if i in (0, 3):
            snapshot, book = facts.get('serverSnapshot', {}), facts.get('actualBook', {})
            wanted = {'triedCount': 0, 'progressCount': 0, 'earnedHearts': 0, 'nextMilestone': 3, 'foodsToNext': 3,
                      'sharedMeals': 0, 'halfNutritionRemainder': 0, 'allowFeeding': False, 'feeds': 0}
            check(all(snapshot.get(k) == v for k, v in wanted.items()) and book.get('tab') == (3 if i == 0 else 0)
                  and book.get('rowCount') == (10 if i == 0 else 0) and book.get('triedFoodIds') == []
                  and book.get('snapshotMatchesReceived') is True and book.get('acceptFoodLabel') == 'Accept food: OFF',
                  'Actual book does not agree with server OFF preference: ' + name)
        if i == 0:
            check(facts.get('nativeToggleActivations') == 1 and facts.get('serverAcknowledgedAllowFeeding') is False,
                  'Exactly one acknowledged native opt-out activation required')
        elif i == 1:
            check(facts.get('disconnectControl') == 'Disconnect' and facts.get('oldConnectionClosed') is True
                  and facts.get('pauseMenuEntryPoint') == 'Minecraft.pauseGame(false)'
                  and facts.get('productionSnapshotCleared') is True
                  and facts.get('returnedMenu') in ('multiplayer', 'title') and facts.get('returnedScreen')
                  and facts.get('pauseScreenAfterEntry') and facts.get('pauseScreenBeforeDisconnect'),
                  'Normal native departure and cache clearing not established')
        elif i == 3:
            check(facts.get('joinControl') == 'Join Server' and facts.get('addressEnteredThroughNativeField') is True
                  and facts.get('sameIdentity') is True and facts.get('newConnection') is True
                  and facts.get('freshServerSnapshot') is True and facts.get('visiblePlayers') == 2,
                  'Fresh same-identity native rejoin proof missing')
        else:
            check(facts.get('observerConnectionUnchanged') is True and facts.get('recipientPresent') is (i == 4)
                  and facts.get('visiblePlayers') == (2 if i == 4 else 1), 'Observer presence differs from server')
        path = RUN / role / 'screenshots' / filename
        if not check(path.is_file(), 'Original screenshot missing: ' + filename):
            continue
        raw = path.read_bytes()
        check(raw[:8] == b'\x89PNG\r\n\x1a\n', 'Invalid original PNG: ' + filename)
        width, height = struct.unpack('>II', raw[16:24])
        detail = next((c for c in data['client-' + role + '-result'].get('captureDetails', []) if c['filename'] == filename), {})
        captured = (bound and detail.get('commandId') == s.get('command_id') and detail.get('framebufferWidth') == width
                    and detail.get('framebufferHeight') == height and detail.get('worldOpened') is connected
                    and detail.get('networkConnected') is connected and detail.get('syntheticSnapshot') is False
                    and 'capture:' + filename.removesuffix('.png') in data['runtime-' + role].get('checkpoints', []))
        check(captured, 'Original screenshot lacks completed runtime binding: ' + filename)
        dest = OUT / 'screenshots/recipient-rejoin' / filename
        dest.parent.mkdir(parents=True, exist_ok=True); shutil.copyfile(path, dest)
        manifest['screenshots'].append({'scenario': name, 'role': role, 'file': str(dest.relative_to(OUT)),
                                        **identity(dest), 'width': width, 'height': height, 'run_id': run,
                                        'production_commit': SOURCE_COMMIT, 'harness_commit': commit,
                                        'tested_jar_sha256': SHA, 'original_unmodified': True, 'runtime_bound': captured,
                                        'client_facts': facts, 'capture_details': detail})
    final = server.get('rejoin', {})
    check(final.get('recipient_departures') == 1 and final.get('recipient_rejoins') == 1
          and final.get('recipient_connected') is True and final.get('recipient_same_identity') is True
          and final.get('recipient_new_player') is True and final.get('recipient_new_connection') is True
          and final.get('observer_connection_unchanged') is True and final.get('receiving_meals') is False,
          'Final server rejoin state incomplete')
    manifest['rejoin_result'] = {'verified': not issues, 'server': final,
                                'meal_interactions': server.get('real_network_interactions'),
                                'client_server_preference': 'OFF' if not issues else 'not fully verified',
                                'identity_data_exported': False}
    if not issues:
        manifest['status'] = 'complete'
    write(OUT / 'manifest.json', manifest)
    lines = ['# NomNomUwU exact beta.6 recipient rejoin evidence', '',
             f"Status: **{manifest['status']}**. [Hosted run {run}]({manifest['run_url']}).",
             f'Harness commit: {commit}. Production commit: {SOURCE_COMMIT}; original build run {SOURCE_RUN}.',
             f'{JAR}: {BYTES} bytes. SHA-256: {SHA}. Reused without rebuilding.', '',
             '## Focused boundary', '', manifest['scope'],
             'Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1+2-LTS in all three packaged-JAR processes.',
             'The recipient uses the actual book receiving control. The fixture opens the real vanilla pause menu via Minecraft.pauseGame(false), then uses Tab/Enter on Disconnect and native Direct Connection/Join Server controls.',
             'The server observes one departure and one new ServerPlayer/TCP connection with the same internal UUID. Only equality booleans leave the fixture.',
             'The production client clears its snapshot while disconnected. Its new post-login snapshot and newly opened book must show OFF and agree with the retained authoritative record.',
             'The other client remains on its original connection and observes recipient absence and return. Zero meal interactions; no refusal matrix rerun.',
             'The disconnected-menu PNG is an actual native Minecraft menu capture with no world or server connection at that moment, explicitly recorded as such.', '',
             '| Scenario | Client | Original capture |', '|---|---|---|']
    lines += [f"| {s['scenario']} | {s['role']} | [{Path(s['file']).name}]({s['file']}) |" for s in manifest['screenshots']]
    lines += ['', '[Server observations](results/server-result.json), [client A](results/client-a-result.json), [client B](results/client-b-result.json).',
              'Runtime proofs, native input acknowledgements and original screenshot hashes are in results/ and manifest.json.', '',
              '## Retained evidence', '',
              f'[Complete original beta.6 opt-out bundle]({PRIOR}/index.md), run {REUSE_RUN}, all 256 files retained byte-for-byte without rerunning.',
              'First reconnect attempt 46994845321 stopped before departure because its hosted Escape callback did not open PauseScreen. Original incomplete results and its original OFF capture remain under rejoin-menu-entry-failure/.',
              'The shared prior-beta6-optout subtree is stored once at ../prior-beta6-optout relative to that failed-attempt folder. This continuation changes only pause-menu entry in the fixture, not production or connection handling.',
              'Second attempt 46995799063 also stopped at the fixture screen-name assertion before any departure. Its 12 original files are retained in rejoin-menu-observation-failure/; shared prior subtrees remain alongside it.',
              'The continuation identifies the real native controls, records actual runtime screen names, and guards the input driver against render re-entry. Same-identity, new-TCP, cleared-cache and fresh OFF-book gates remain unchanged.',
              'Nested meal, cookbook, narration, headless and failed-attempt originals keep their source run/JAR identities and scope. No headless result is represented by a screenshot.', '',
              '## Scope limits', '']
    lines += ['- ' + gap for gap in manifest['gaps']]
    if issues:
        lines += ['', '## Incomplete checks', ''] + ['- ' + issue for issue in issues]
    (OUT / 'index.md').write_text('\n'.join(lines) + '\n')
    print('NOMNOM_REJOIN_EVIDENCE ' + manifest['status'] + ' screenshots=' + str(len(manifest['screenshots'])))
    if issues:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
