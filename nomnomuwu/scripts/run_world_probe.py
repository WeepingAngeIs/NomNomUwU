#!/usr/bin/env python3
"""Only the uncovered world comparison: same exact JAR, stable view, native keys."""
import os
import re
import subprocess
import time
import run_narration as base
import run_world_view as fixture
from world_probe_inputs import verify, SHA

ROOT, RUN, SHARED = base.ROOT, base.RUN, base.SHARED
require, read, write = base.require, base.read, base.write


def main():
    require(os.environ.get('NOM_WORLD_PROBE') == 'true', 'WORLD_PROBE_MODE_REQUIRED')
    # Reuse only the fixture's setup; its broad completed native sequence is not called.
    fixture.prepare(verify_candidate=verify)
    outcome = {'status': 'failed', 'scope': 'Uncovered live-world visibility comparison at normal and compact GUI sizes',
               'tested_jar_sha256': SHA, 'production_rebuilt': False, 'commands': [],
               'prior_native_sequence_rerun': False, 'emi_installed': False}
    sequence = 0

    def command(action, *, screen='NomJournalScreen', capture=None, **properties):
        nonlocal sequence
        sequence += 1
        item = {'id': sequence, 'action': action, 'screen': screen, **properties}
        if capture: item['capture'] = capture + '.png'
        write(SHARED / 'command.json', item)
        ack = base.wait_file('ack.json', 45, lambda value: value.get('id') == sequence)
        require(ack.get('ok'), 'WORLD_PROBE_INPUT_FAILED')
        outcome['commands'].append(ack)
        print('NOMNOM_WORLD_PROBE_INPUT_PASS ' + str(sequence) + ' ' + (capture or action), flush=True)
        return ack

    try:
        base.start('pulse', ['pulseaudio', '-n', '--daemonize=no', '--exit-idle-time=-1', '--use-pid-file=false',
                            '--disable-shm=true', '--file=' + str(RUN / 'pulse.pa')])
        deadline = time.monotonic() + 20
        while subprocess.run(['pactl', 'info'], env=base.env(), stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL).returncode != 0:
            base.healthy(); require(time.monotonic() < deadline, 'PRIVATE_AUDIO_SINK_START_FAILED'); time.sleep(.2)
        launches = read(ROOT / 'build/narration-launches.json')
        base.start('server', ['bash', launches['server']]); base.wait_file('server-ready.json', 180)
        base.start('xvfb', ['Xvfb', ':93', '-screen', '0', '1280x800x24', '-nolisten', 'tcp']); time.sleep(2)
        client = base.start('client', ['bash', launches['client']], ':93'); base.wait_file('client-ready.json', 180)
        write(SHARED / 'audio-runtime.json', base.native_packages(client))
        command('eat', screen='world')
        # Let the ordinary one-time vanilla login notices settle; no toast/HUD is disabled.
        for _ in range(20):
            base.healthy(); time.sleep(1)
        for case, w, h, scale, scene_id in [('normal', 1280, 720, 2, 10), ('compact', 960, 720, 3, 20)]:
            command('ui-size', screen='world', width=w, height=h, scale=scale)
            write(SHARED / 'scene-command.json', {'id': scene_id, 'state': 0, 'resetView': True})
            base.wait_file('scene-ack.json', 15, lambda value: value.get('id') == scene_id)
            command('ui-live', screen='world', state=0, levelView=True, capture=case + '-01-world-before')
            command('ui-open', chapter='Tried')
            before = command('ui-activate', label='Cookbook', chapter='Cookbook', capture=case + '-03-cookbook')
            write(SHARED / 'scene-command.json', {'id': scene_id + 1, 'state': 1, 'resetView': False})
            base.wait_file('scene-ack.json', 15, lambda value: value.get('id') == scene_id + 1)
            after = command('ui-live', state=1, chapter='Cookbook', capture=case + '-04-live-world')
            require(after['facts']['gameTime'] > before['facts']['gameTime'] + 5, 'WORLD_DID_NOT_TICK_BEHIND_BOOK')
            command('ui-close', screen='world', via='Escape', capture=case + '-11-world-after')
        sequence += 1; base.command(sequence, 'finish')
        base.wait_file('client-result.json', 30); base.wait_file('server-result.json', 30)
        verify(); outcome['production_bytes_unchanged_after_run'] = True
        outcome['status'] = 'passed'
    except Exception as failure:
        code = str(failure)
        outcome['failure_code'] = code if re.fullmatch(r'[A-Z0-9_]{1,100}', code) else 'WORLD_PROBE_SUPERVISOR_FAILURE'
        print('NOMNOM_WORLD_PROBE_FAILURE ' + outcome['failure_code'], flush=True)
    finally:
        for _, process in reversed(base.PROCESSES): base.stop(process)
        for log in base.LOGS: log.close()
        base.diagnostics(); write(SHARED / 'supervisor-result.json', outcome)
    print('NOMNOM_WORLD_PROBE_SUPERVISOR ' + outcome['status'], flush=True)
    if outcome['status'] != 'passed': raise SystemExit(1)


if __name__ == '__main__': main()
