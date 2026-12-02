#!/usr/bin/env python3
"""Fingerprint beta.5 and reject any production change outside book cleanup/version."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile
from interruption_inputs import verify as verify_prior
from narration_inputs import DEST, JAR as PRIOR_JAR, SHA as PRIOR_SHA, REPO, require

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.1.0-beta.5'
JAR = 'NomNomUwU-1.21.1-neoforge-' + VERSION + '.jar'


def verify():
    verify_prior()
    record = json.loads((DEST / 'input-provenance.json').read_text())
    jar = record['production_jar']; path = DEST / JAR
    require(record['rebuilt'] and record['only_book_close_and_version_changed']
            and jar['file'] == JAR and jar['version'] == VERSION
            and path.stat().st_size == jar['bytes'] and hashlib.sha256(path.read_bytes()).hexdigest() == jar['sha256']
            and (ROOT / 'build/libs' / JAR).read_bytes() == path.read_bytes(), 'CLOSE_FIX_CANDIDATE_CHANGED')
    require(record['production_source']['commit'] == os.environ['GITHUB_SHA']
            and record['production_source']['run_id'] == os.environ['GITHUB_RUN_ID'], 'CLOSE_FIX_BUILD_SOURCE_MISMATCH')
    return record


def fingerprint():
    subprocess.run([sys.executable, str(ROOT / 'scripts/audit_jar.py')], check=True)
    built = ROOT / 'build/libs' / JAR
    identity = json.loads((ROOT / 'build/libs/provenance.json').read_text())
    require(identity['file'] == JAR and identity['version'] == VERSION, 'BETA5_BUILD_REQUIRED')
    with zipfile.ZipFile(DEST / PRIOR_JAR) as old, zipfile.ZipFile(built) as new:
        names = {n for n in old.namelist() if not n.endswith('/')}
        require(names == {n for n in new.namelist() if not n.endswith('/')}, 'UNEXPECTED_PRODUCTION_ENTRY_CHANGE')
        changed = sorted(n for n in names if old.read(n) != new.read(n))
        allowed = lambda n: n in {'META-INF/MANIFEST.MF', 'META-INF/neoforge.mods.toml'} or bool(re.fullmatch(
            r'dev/anya/nomnomuwu/client/NomJournalScreen(?:\$[A-Za-z0-9_]+)?\.class', n))
        require(all(allowed(n) for n in changed) and 'dev/anya/nomnomuwu/client/NomJournalScreen.class' in changed,
                'UNRELATED_PRODUCTION_CHANGE')
        for n in ('META-INF/MANIFEST.MF', 'META-INF/neoforge.mods.toml'):
            require(old.read(n).replace(b'0.1.0-beta.4', b'0.1.0-beta.5') == new.read(n), 'UNEXPECTED_METADATA_CHANGE')
    audit = {'status': 'passed', 'baseline_jar': PRIOR_JAR, 'baseline_sha256': PRIOR_SHA,
             'candidate_jar': JAR, 'candidate_sha256': identity['sha256'], 'changed_entries': changed,
             'unchanged_entry_count': len(names) - len(changed), 'only_book_close_and_version_changed': True,
             'meaning': 'Only book screen lifecycle code/associated line tables and version metadata differ; prior tests retain beta.4 provenance.'}
    shutil.copyfile(built, DEST / JAR)
    record = json.loads((DEST / 'input-provenance.json').read_text())
    record.update(rebuilt=True, only_book_close_and_version_changed=True, close_fix_audit=audit,
                  production_jar={k: identity[k] for k in ('file', 'bytes', 'sha256', 'version')},
                  production_source={'repository': REPO, 'commit': os.environ['GITHUB_SHA'],
                                     'run_id': os.environ['GITHUB_RUN_ID'], 'reused_without_rebuild': False})
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    (DEST / 'close-fix-audit.json').write_text(json.dumps(audit, indent=2) + '\n')
    verify()
    print('NOMNOM_CLOSE_FIX_FINGERPRINT ' + json.dumps(record['production_jar']))


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_NARRATION_CLOSE_FIX') == 'true', 'AUTHORIZED_HOSTED_CLOSE_FIX_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fingerprint', 'verify'}, 'EXPECTED_FINGERPRINT_OR_VERIFY')
    if sys.argv[1] == 'fingerprint': fingerprint()
    else:
        verify()
        subprocess.run([sys.executable, str(ROOT / 'scripts/audit_jar.py'), '--verify-existing'], check=True)
