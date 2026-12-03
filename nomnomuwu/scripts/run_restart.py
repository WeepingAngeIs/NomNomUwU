#!/usr/bin/env python3
"""One normal restart of this run's new disposable save; never launch outside Actions."""
import hashlib
import os
from pathlib import Path
import re
import socket
import time
from run_connected import ROOT, RUN, SHARED, PROCESSES, clean_env, start, read_json, write_json, terminate_all
from restart_inputs import REPO, DEST, JAR, SHA, BYTES, require, verify

PHASES = ('seed', 'restored')


def environment(phase, display=None):
    value = clean_env(display)
    value['NOM_RESTART_PHASE'] = phase
    return value


def check_failure(phase):
    directory = SHARED / phase
    for name in ('server-result', 'client-a-result', 'client-b-result'):
        value = read_json(directory / (name + '.json'))
        require(not value or value.get('status') != 'failed', 'RESTART_' + phase.upper() + '_SCENARIO_FAILED')


def run_phase(phase, launches, outcome):
    directory = SHARED / phase
    require(not directory.exists(), 'FRESH_PHASE_COORDINATION_REQUIRED')
    directory.mkdir()
    games = {'server': start(phase + '-server', ['bash', launches['server']], environment(phase))}
    outcome['started_roles'].append(phase + '-server')
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        check_failure(phase)
        require(games['server'].poll() is None, 'RESTART_SERVER_EXITED_BEFORE_READY')
        if read_json(directory / 'server-ready.json'):
            try:
                with socket.create_connection(('127.0.0.1', 25565), timeout=0.5):
                    break
            except OSError:
                pass
        time.sleep(1)
    else:
        raise RuntimeError('RESTART_SERVER_START_TIMEOUT')
    games['a'] = start(phase + '-a', ['bash', launches['a']], environment(phase, ':91'))
    outcome['started_roles'].append(phase + '-a')
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        check_failure(phase)
        require(games['a'].poll() is None, 'RESTART_CLIENT_A_STARTUP_EXIT')
        if read_json(directory / 'joined-a.json'):
            break
        time.sleep(1)
    else:
        raise RuntimeError('RESTART_CLIENT_A_JOIN_TIMEOUT')
    games['b'] = start(phase + '-b', ['bash', launches['b']], environment(phase, ':92'))
    outcome['started_roles'].append(phase + '-b')
    deadline = time.monotonic() + 600
    while time.monotonic() < deadline:
        check_failure(phase)
        results = {role: read_json(directory / ('server-result.json' if role == 'server'
                                               else f'client-{role}-result.json')) for role in games}
        complete = all(r and r.get('status') == 'passed' for r in results.values())
        for role, process in games.items():
            code = process.poll()
            if code is not None:
                require(code == 0 and results[role] and results[role].get('status') == 'passed',
                        'RESTART_GAME_EXITED_WITHOUT_NORMAL_COMPLETION')
        if complete and all(p.poll() == 0 for p in games.values()):
            stopped = read_json(directory / 'server-stopped.json') or {}
            require(stopped.get('restart_phase') == phase and stopped.get('normal_stop_requested')
                    and stopped.get('server_stopped_event') and stopped.get('scenario_complete')
                    and stopped.get('entry_point') == 'vanilla stop command', 'NORMAL_SERVER_STOP_PROOF_REQUIRED')
            outcome['phases'][phase] = {'status': 'passed', 'normal_stop': True,
                'server_stopped_event': True, 'game_exit_codes': {role: p.poll() for role, p in games.items()},
                'forced_game_termination': False, 'clients': 2, 'server': 'dedicated'}
            return games['server'].pid
        time.sleep(1)
    raise RuntimeError('RESTART_PHASE_TIMEOUT')


def private_saved_files(world):
    """Observe saved bytes internally. Neither raw files, names nor identity hashes are exported."""
    require(world.is_dir() and not world.is_symlink(), 'THIS_RUN_DISPOSABLE_SAVE_REQUIRED')
    private = read_json(SHARED / 'restart-private.json') or {}
    require(private.get('run') == os.environ['GITHUB_RUN_ID'] and private.get('commit') == os.environ['GITHUB_SHA']
            and Path(private.get('private_world_path', '/missing')).resolve() == world.resolve(),
            'SAME_RUN_PRIVATE_HANDOFF_REQUIRED')
    for name in ('level.dat', 'data/nomnomuwu.dat'):
        require((world / name).is_file() and (world / name).stat().st_size > 0, 'SAVED_PRODUCTION_DATA_REQUIRED')
    identities = private.get('private_identities', {})
    require(set(identities) == {'a', 'b'}, 'BOTH_ORIGINAL_IDENTITIES_REQUIRED')
    for identifier in identities.values():
        require(re.fullmatch(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', identifier) is not None,
                'INVALID_PRIVATE_FIXTURE_IDENTITY')
        require((world / 'playerdata' / (identifier + '.dat')).is_file(), 'BOTH_SAVED_PLAYERS_REQUIRED')
    files = {}
    for path in sorted(world.rglob('*')):
        require(not path.is_symlink(), 'SAVED_FIXTURE_SYMLINK_FORBIDDEN')
        if path.is_file():
            files[str(path.relative_to(world))] = hashlib.sha256(path.read_bytes()).hexdigest()
    require(len(files) >= 4, 'SAVED_WORLD_INCOMPLETE')
    return files


def selected_diagnostics():
    excerpts = {}
    for phase in PHASES:
        for role in ('server', 'a', 'b'):
            key = phase + '-' + role
            path = RUN / (key + '-process.log')
            if not path.is_file():
                continue
            lines = []
            for line in path.read_text(errors='replace').splitlines():
                if not (re.search(r'(?:[\w.$]+(?:Exception|Error):|NOMNOMUWU_CONNECTED_.*FAIL|LLVM ERROR|SIGSEGV|SIGABRT|'
                                  r'fatal error|Out of memory|Native memory allocation|pthread_create|std::bad_alloc|'
                                  r'Aborted|GLFW error|GLXBad|X Error|double free|corrupted size)', line, re.I)
                        or 'at dev.anya.nomnomuwu.connected.' in line):
                    continue
                if any(v in line.lower() for v in ('token', 'secret', 'authorization', 'session', 'password')):
                    continue
                line = re.sub(r'(?:/[A-Za-z0-9_.,@+%:=~-]+){2,}', '<runner-path>', line)
                line = re.sub(r'\b[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\b', '<fixture-id>', line)
                line = re.sub(r'\b(?:[0-9]{1,3}\.){3}[0-9]{1,3}(?::[0-9]+)?\b', '<loopback>', line)
                lines.append(line[:500])
                if len(lines) == 40:
                    break
            excerpts[key] = lines
    write_json(SHARED / 'selected-diagnostics.json', excerpts)


def main():
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_RESTART_BETA6') == 'true', 'AUTHORIZED_HOSTED_RESTART_REQUIRED')
    verify()
    jar = DEST / JAR
    require(jar.stat().st_size == BYTES and hashlib.sha256(jar.read_bytes()).hexdigest() == SHA,
            'EXACT_BETA6_INPUT_REQUIRED')
    world = RUN / 'server/fixture-world'
    require(not world.exists() and not (SHARED / 'supervisor-result.json').exists()
            and not (SHARED / 'restart-private.json').exists(), 'FRESH_DISPOSABLE_RUN_REQUIRED')
    SHARED.mkdir(parents=True, exist_ok=True)
    launches = read_json(ROOT / 'build/connected-launches.json')
    for role in ('server', 'a', 'b'):
        (RUN / role).mkdir(parents=True, exist_ok=True)
        require(Path(launches[role]).is_file(), 'PREPARED_GAME_LAUNCH_MISSING')
    # Identical approved fixture setup, written once before the new world is created.
    (RUN / 'server/eula.txt').write_text('eula=true\n')
    (RUN / 'server/server.properties').write_text(
        'server-ip=127.0.0.1\nserver-port=25565\nonline-mode=false\nenforce-secure-profile=false\n'
        'level-name=fixture-world\nlevel-type=minecraft:flat\nlevel-seed=12345\n'
        'generate-structures=false\nmax-players=2\nview-distance=3\nsimulation-distance=3\n'
        'spawn-protection=0\ngamemode=survival\ndifficulty=normal\npvp=false\n'
        'enable-query=false\nenable-rcon=false\nwhite-list=false\n'
        'motd=Disposable NomNomUwU connected verification\n')
    for role in ('a', 'b'):
        (RUN / role / 'options.txt').write_text(
            'autoJump:false\nenableVsync:false\nmaxFps:30\nrenderDistance:4\nsimulationDistance:4\n'
            'guiScale:2\npauseOnLostFocus:false\nonboardAccessibility:false\ntutorialStep:none\n'
            'narrator:0\nfullscreen:false\nsoundCategory_master:0.0\nskipMultiplayerWarning:true\n')
    outcome = {'status': 'failed', 'process_scope': 'two sequential dedicated server JVMs, each with two independent graphical clients',
               'network_scope': 'runner loopback only', 'production_rebuilt': False,
               'tested_jar_sha256': SHA, 'emi_installed': False, 'started_roles': [], 'phases': {},
               'completed_restarts': 0, 'world_input': 'created-during-this-run-only', 'saved_player_data_exported': False}
    try:
        for role, display in (('a', ':91'), ('b', ':92')):
            start('xvfb-' + role, ['Xvfb', display, '-screen', '0', '1280x800x24', '-nolisten', 'tcp'], clean_env())
        time.sleep(2)
        first_pid = run_phase('seed', launches, outcome)
        saved = private_saved_files(world)
        outcome['saved_production_and_player_files_present'] = True
        outcome['saved_world_file_count'] = len(saved)
        # Read-only equality check immediately before reopening, never edit/copy/reset the saved state.
        require(private_saved_files(world) == saved, 'SAVE_CHANGED_BETWEEN_NORMAL_STOP_AND_REOPEN')
        outcome['save_bytes_unchanged_before_reopen'] = True
        outcome['same_world_directory'] = True
        second_pid = run_phase('restored', launches, outcome)
        require(first_pid != second_pid, 'NEW_DEDICATED_SERVER_PROCESS_REQUIRED')
        outcome['new_server_process'] = True
        outcome['completed_restarts'] = 1
        require(jar.stat().st_size == BYTES and hashlib.sha256(jar.read_bytes()).hexdigest() == SHA,
                'PRODUCTION_JAR_CHANGED_DURING_RUN')
        outcome['production_bytes_unchanged_after_run'] = True
        outcome['status'] = 'passed'
    except Exception as error:
        code = str(error)
        outcome['failure_code'] = code if code.replace('_', '').isalnum() and len(code) <= 100 else 'RESTART_SUPERVISOR_FAILURE'
    finally:
        # On success all six game processes have already exited normally; only Xvfb remains.
        outcome['game_processes_alive_before_cleanup'] = [r for r, p in PROCESSES
                                                        if not r.startswith('xvfb-') and p.poll() is None]
        terminate_all()
        selected_diagnostics()
        outcome['process_exit_codes'] = {role: process.poll() for role, process in PROCESSES}
        write_json(SHARED / 'supervisor-result.json', outcome)
    print('NOMNOM_RESTART_SUPERVISOR ' + outcome['status'])
    if outcome['status'] != 'passed':
        print('NOMNOM_RESTART_FAILURE ' + outcome.get('failure_code', 'UNKNOWN'))
        raise SystemExit(1)


if __name__ == '__main__':
    main()
