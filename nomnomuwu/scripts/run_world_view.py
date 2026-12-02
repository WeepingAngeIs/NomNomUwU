#!/usr/bin/env python3
"""Render the exact packaged candidate with native input and live world controls."""
import json
import os
import re
import subprocess
import time
import run_narration as base
from world_view_inputs import verify, REPO

ROOT, RUN, SHARED = base.ROOT, base.RUN, base.SHARED
require, read, write = base.require, base.read, base.write


def prepare(verify_candidate=verify):
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_WORLD_VIEW') == 'true', 'AUTHORIZED_HOSTED_WORLD_VIEW_REQUIRED')
    verify_candidate()
    require(not (RUN / 'server/narration-fixture-world').exists()
            and not (SHARED / 'supervisor-result.json').exists(), 'FRESH_DISPOSABLE_WORLD_VIEW_REQUIRED')
    for path in (SHARED, RUN / 'server', RUN / 'client', RUN / 'runtime'):
        path.mkdir(parents=True, exist_ok=True)
    RUN.chmod(0o700); (RUN / 'runtime').chmod(0o700)
    (RUN / 'pulse.pa').write_text('load-module module-native-protocol-unix socket=' + str(RUN / 'pulse.sock') + ' auth-anonymous=1\n'
                                 'load-module module-null-sink sink_name=nomnom_narration rate=24000 channels=1\n'
                                 'set-default-sink nomnom_narration\nset-default-source nomnom_narration.monitor\n')
    (RUN / 'asound.conf').write_text('pcm.!default { type pulse }\nctl.!default { type pulse }\n')
    (RUN / 'server/eula.txt').write_text('eula=true\n')
    (RUN / 'server/server.properties').write_text(
        'server-ip=127.0.0.1\nserver-port=25565\nonline-mode=false\nenforce-secure-profile=false\n'
        'level-name=narration-fixture-world\nlevel-type=minecraft:flat\nlevel-seed=12345\n'
        'generate-structures=false\nmax-players=1\nview-distance=3\nsimulation-distance=3\n'
        'spawn-protection=0\ngamemode=survival\ndifficulty=normal\npvp=false\nenable-query=false\nenable-rcon=false\n')
    (RUN / 'client/options.txt').write_text(
        'autoJump:false\nenableVsync:false\nmaxFps:30\nrenderDistance:4\nsimulationDistance:4\n'
        'guiScale:2\npauseOnLostFocus:false\nonboardAccessibility:false\ntutorialStep:none\n'
        'narrator:1\nfullscreen:false\nsoundCategory_master:1.0\nsoundCategory_music:0.0\nlang:en_us\nskipMultiplayerWarning:true\n')


def main():
    prepare()
    identity = read(base.DEST / 'input-provenance.json')
    outcome = {'status': 'failed', 'scope': 'World-visible book at 640x360 and 320x240 GUI sizes with native input',
               'tested_jar_sha256': identity['production_jar']['sha256'], 'commands': [],
               'prior_passing_batches_rerun': False, 'emi_installed': False,
               'audio_scope': 'No new recording. Complete actual beta.5 close/reopen audio retained with original provenance.'}
    sequence = 0

    def command(action, *, screen='NomJournalScreen', capture=None, **properties):
        nonlocal sequence
        sequence += 1
        item = {'id': sequence, 'action': action, 'screen': screen, **properties}
        if capture: item['capture'] = capture + '.png'
        write(SHARED / 'command.json', item)
        ack = base.wait_file('ack.json', 45, lambda value: value.get('id') == sequence)
        require(ack.get('ok'), 'WORLD_VIEW_INPUT_FAILED')
        outcome['commands'].append(ack)
        print('NOMNOM_WORLD_VIEW_INPUT_PASS ' + str(sequence) + ' ' + (capture or action), flush=True)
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
        for case, w, h, scale, state in [('normal', 1280, 720, 2, 1), ('compact', 960, 720, 3, 0)]:
            command('ui-size', screen='world', capture=case + '-01-world-before', width=w, height=h, scale=scale)
            command('ui-open', capture=case + '-02-journal', chapter='Tried')
            before = command('ui-click', label='Cookbook', chapter='Cookbook', capture=case + '-03-cookbook')
            write(SHARED / 'scene-command.json', {'id': state + 1 if case == 'normal' else 3, 'state': state})
            base.wait_file('scene-ack.json', 15, lambda value: value.get('state') == state)
            after = command('ui-live', state=state, chapter='Cookbook', capture=case + '-04-live-world')
            require(after['facts']['gameTime'] > before['facts']['gameTime'] + 5, 'WORLD_DID_NOT_TICK_BEHIND_BOOK')
            command('ui-click', label='Bread', screen='NomRecipeScreen', capture=case + '-05-recipe')
            command('ui-key', key='Escape', chapter='Cookbook')
            command('ui-click', label='Together', chapter='Together', capture=case + '-06-together')
            # Each newly sized layout must keep its native wheel and reduced-motion control usable.
            command('ui-scroll', chapter='Together', reduced=False, capture=case + '-07-page-turn')
            command('ui-click', label='Motion: on', chapter='Together', reduced=True)
            command('ui-key', key='Home', chapter='Together')
            command('ui-scroll', chapter='Together', reduced=True, capture=case + '-08-reduced-motion')
            command('ui-click', label='Motion: reduced', reduced=False, chapter='Together')
            command('ui-click', label='Server settings' if case == 'normal' else 'Settings',
                    screen='NomSettingsScreen', capture=case + '-09-settings')
            command('ui-click', label='Next page', screen='NomSettingsScreen', capture=case + '-10-settings-next')
            command('ui-click', label='Back to journal', chapter='Tried')
            command('ui-close', screen='world', via='Done' if case == 'normal' else 'Escape',
                    capture=case + '-11-world-after')
        sequence += 1; base.command(sequence, 'finish')
        base.wait_file('client-result.json', 30); base.wait_file('server-result.json', 30)
        verify(); outcome['production_bytes_unchanged_after_run'] = True
        outcome['status'] = 'passed'
    except Exception as failure:
        code = str(failure)
        outcome['failure_code'] = code if re.fullmatch(r'[A-Z0-9_]{1,100}', code) else 'WORLD_VIEW_SUPERVISOR_FAILURE'
        print('NOMNOM_WORLD_VIEW_FAILURE ' + outcome['failure_code'], flush=True)
    finally:
        for _, process in reversed(base.PROCESSES): base.stop(process)
        for log in base.LOGS: log.close()
        base.diagnostics(); write(SHARED / 'supervisor-result.json', outcome)
    print('NOMNOM_WORLD_VIEW_SUPERVISOR ' + outcome['status'], flush=True)
    if outcome['status'] != 'passed': raise SystemExit(1)


if __name__ == '__main__': main()
