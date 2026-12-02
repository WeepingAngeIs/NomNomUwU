#!/usr/bin/env python3
"""Reuse complete beta.5 evidence; build/audit only the authorized book-layout change."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile
from fetch_connected_inputs import REPO, request, extract
from narration_inputs import DEST, require

ROOT = Path(__file__).resolve().parents[1]
PRIOR_RUN = 46934276289
PRIOR_COMMIT = '392a4ea0537f8fa8bda535397ce134e0f6083f7e'
PRIOR_JAR = 'NomNomUwU-1.21.1-neoforge-0.1.0-beta.5.jar'
PRIOR_SHA = '439853db239740b2f76919d6dd24fa04d7e0b596fe3110d1505eb50526b11069'
VERSION = '0.1.0-beta.6'
JAR = 'NomNomUwU-1.21.1-neoforge-' + VERSION + '.jar'
ARTIFACTS = [
    (15635177235, 'NomNomUwU-test-jar', '3e9a65bd19127b67dcb862aeaf96baa5d63cecf49a128a3c89b5d54c3c0641c6', 'source-jar'),
    (15634982381, 'NomNomUwU-evidence', '9547a26055fadf6dfe141b723804f6c5b8e7223a86a3ff3b8453194536526e63', 'prior-beta5'),
]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def fetch():
    run = request(f'actions/runs/{PRIOR_RUN}')
    require(run['head_sha'] == PRIOR_COMMIT and run['status'] == 'completed'
            and run['conclusion'] == 'success', 'PRIOR_BETA5_RUN_NOT_EXPECTED_GREEN')
    DEST.mkdir(parents=True, exist_ok=True)
    sources = []
    for artifact_id, name, digest, directory in ARTIFACTS:
        meta = request(f'actions/artifacts/{artifact_id}')
        require(meta['name'] == name and not meta['expired']
                and meta['workflow_run']['id'] == PRIOR_RUN, 'PRIOR_BETA5_ARTIFACT_MISMATCH')
        data = request(f'actions/artifacts/{artifact_id}/zip', binary=True)
        require(hashlib.sha256(data).hexdigest() == digest, 'PRIOR_BETA5_ARCHIVE_HASH_MISMATCH')
        extract(data, DEST / directory)
        sources.append({'artifact_id': artifact_id, 'name': name, 'archive_sha256': digest})
    source = DEST / 'source-jar/narration-inputs' / PRIOR_JAR
    require(source.stat().st_size == 131119 and sha(source) == PRIOR_SHA, 'PRIOR_BETA5_JAR_MISMATCH')
    shutil.copyfile(source, DEST / PRIOR_JAR)
    manifest = json.loads((DEST / 'prior-beta5/manifest.json').read_text())
    require(manifest['status'] == 'complete' and manifest['runtime_verified']
            and manifest['harness_commit'] == PRIOR_COMMIT and manifest['production_jar']['sha256'] == PRIOR_SHA,
            'PRIOR_BETA5_EVIDENCE_MISMATCH')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'artifacts': sources,
              'prior_evidence': {'run_id': str(PRIOR_RUN), 'commit': PRIOR_COMMIT, 'rerun': False,
                                 'directory': 'prior-beta5', 'jar_sha256': PRIOR_SHA},
              'prior_files': {str(p.relative_to(DEST / 'prior-beta5')): sha(p)
                              for p in (DEST / 'prior-beta5').rglob('*') if p.is_file()},
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    print('NOMNOM_WORLD_VIEW_INPUTS_VERIFIED prior_run=' + str(PRIOR_RUN))


def disassemble(path, name):
    java = Path(os.environ['JAVA_HOME']) / 'bin/javap'
    result = subprocess.run([str(java), '-classpath', str(path), '-c', '-p', name],
                            check=True, capture_output=True, text=True)
    return re.sub(r'#\d+', '#CONSTANT', result.stdout)


def removed_method(text):
    match = re.search(r'  public void removed\(\);\n(.*?)(?=\n  (?:public|protected|private|static)|\Z)', text, re.S)
    require(match is not None, 'BOOK_REMOVAL_METHOD_MISSING')
    require('GameNarrator.clear' in match[1], 'NATIVE_NARRATION_CLEANUP_MISSING')
    return match[1].strip()


def fingerprint():
    subprocess.run([sys.executable, str(ROOT / 'scripts/audit_jar.py')], check=True)
    built = ROOT / 'build/libs' / JAR
    identity = json.loads((ROOT / 'build/libs/provenance.json').read_text())
    require(identity['file'] == JAR and identity['version'] == VERSION, 'BETA6_BUILD_REQUIRED')
    with zipfile.ZipFile(DEST / PRIOR_JAR) as old, zipfile.ZipFile(built) as new:
        names = {n for n in old.namelist() if not n.endswith('/')}
        require(names == {n for n in new.namelist() if not n.endswith('/')}, 'UNEXPECTED_PRODUCTION_ENTRY_CHANGE')
        changed = sorted(n for n in names if old.read(n) != new.read(n))
        allowed = lambda n: n in {'META-INF/MANIFEST.MF', 'META-INF/neoforge.mods.toml'} or bool(re.fullmatch(
            r'dev/anya/nomnomuwu/client/(?:BookUi|NomJournalScreen)(?:\$[A-Za-z0-9_]+)?\.class', n))
        require(all(allowed(n) for n in changed)
                and 'dev/anya/nomnomuwu/client/BookUi.class' in changed, 'UNRELATED_PRODUCTION_CHANGE')
        for n in ('META-INF/MANIFEST.MF', 'META-INF/neoforge.mods.toml'):
            require(old.read(n).replace(b'0.1.0-beta.5', b'0.1.0-beta.6') == new.read(n), 'UNEXPECTED_METADATA_CHANGE')
    name = 'dev.anya.nomnomuwu.client.NomJournalScreen'
    old_removed = removed_method(disassemble(DEST / PRIOR_JAR, name))
    new_removed = removed_method(disassemble(built, name))
    require(old_removed == new_removed, 'NARRATION_REMOVAL_BYTECODE_CHANGED')
    name = 'dev.anya.nomnomuwu.client.BookUi$Turn'
    require(disassemble(DEST / PRIOR_JAR, name) == disassemble(built, name), 'PAGE_TURN_BEHAVIOR_CHANGED')
    audit = {'status': 'passed', 'baseline_run': str(PRIOR_RUN), 'baseline_commit': PRIOR_COMMIT,
             'baseline_jar': PRIOR_JAR, 'baseline_sha256': PRIOR_SHA,
             'candidate_jar': JAR, 'candidate_sha256': identity['sha256'], 'changed_entries': changed,
             'unchanged_entry_count': len(names) - len(changed), 'only_world_view_and_version_changed': True,
             'narration_removed_method_unchanged': True, 'page_turn_bytecode_unchanged': True,
             'method_comparison': 'javap -c -p, ignoring only numeric constant-pool indices',
             'narration_removed_disassembly_sha256': hashlib.sha256(new_removed.encode()).hexdigest()}
    shutil.copyfile(built, DEST / JAR)
    record = json.loads((DEST / 'input-provenance.json').read_text())
    record.update(rebuilt=True, only_world_view_and_version_changed=True,
                  production_jar={k: identity[k] for k in ('file', 'bytes', 'sha256', 'version')},
                  production_source={'repository': REPO, 'commit': os.environ['GITHUB_SHA'],
                                     'run_id': os.environ['GITHUB_RUN_ID'], 'reused_without_rebuild': False})
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    (DEST / 'world-view-audit.json').write_text(json.dumps(audit, indent=2) + '\n')
    verify()
    print('NOMNOM_WORLD_VIEW_FINGERPRINT ' + json.dumps(record['production_jar']))


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['commit'] == os.environ['GITHUB_SHA'] and record['run_id'] == os.environ['GITHUB_RUN_ID']
            and record['rebuilt'] and record['only_world_view_and_version_changed'], 'WORLD_VIEW_SOURCE_MISMATCH')
    item = record['production_jar']; path = DEST / JAR
    require(item['file'] == JAR and item['version'] == VERSION and path.stat().st_size == item['bytes']
            and sha(path) == item['sha256'] and path.read_bytes() == (ROOT / 'build/libs' / JAR).read_bytes(),
            'WORLD_VIEW_CANDIDATE_CHANGED')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / 'prior-beta5' / name) == digest, 'PRIOR_ORIGINAL_EVIDENCE_CHANGED')
    audit = json.loads((DEST / 'world-view-audit.json').read_text())
    require(audit['status'] == 'passed' and audit['narration_removed_method_unchanged']
            and audit['page_turn_bytecode_unchanged'], 'REQUIRED_PRESERVATION_AUDIT_MISSING')
    return record


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_WORLD_VIEW') == 'true', 'AUTHORIZED_HOSTED_WORLD_VIEW_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'fingerprint', 'verify'}, 'EXPECTED_WORLD_VIEW_MODE')
    if sys.argv[1] == 'fetch': fetch()
    elif sys.argv[1] == 'fingerprint': fingerprint()
    else:
        verify()
        subprocess.run([sys.executable, str(ROOT / 'scripts/audit_jar.py'), '--verify-existing'], check=True)
