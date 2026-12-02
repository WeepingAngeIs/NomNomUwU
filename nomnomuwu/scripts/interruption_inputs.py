#!/usr/bin/env python3
"""Reuse the exact beta.4 archive and complete green narration/connected evidence."""
import hashlib
import json
import os
import shutil
import sys
from narration_inputs import DEST, SOURCE_RUN, SOURCE_COMMIT, JAR, SHA, BYTES, require, verify as verify_candidate
from fetch_connected_inputs import REPO, request, extract

PRIOR_RUN = 46853241878
PRIOR_COMMIT = 'a1dfab38e8ccb782f5d0ed72c425dd8dde673a00'
ARTIFACTS = [
    (15590781074, 'NomNomUwU-test-jar', 'ece2fcb3837954ae716f72c1459c0ef3e6378e4a77d4474a15fd71c38481fa35', 'source-jar'),
    (15590746239, 'NomNomUwU-evidence', '19290cfbcd4d5d5f20770b2153994b275f47880a1b100ea34345cec875f43f7b', 'prior-narration'),
]


def verify():
    verify_candidate()
    prior = json.loads((DEST / 'prior-narration/manifest.json').read_text())
    require(prior['status'] == 'complete' and prior['run_id'] == str(PRIOR_RUN)
            and prior['harness_commit'] == PRIOR_COMMIT and prior['production_jar']['sha256'] == SHA
            and prior['runtime_verified'] and len(prior['screenshots']) == 4 and len(prior['audio']) == 4,
            'PRIOR_NARRATION_PROOF_MISMATCH')
    return prior


def fetch():
    run = request(f'actions/runs/{PRIOR_RUN}')
    require(run['head_sha'] == PRIOR_COMMIT and run['status'] == 'completed'
            and run['conclusion'] == 'success', 'PRIOR_NARRATION_RUN_NOT_EXPECTED_GREEN')
    DEST.mkdir(parents=True, exist_ok=True)
    sources = []
    for artifact_id, name, sha, directory in ARTIFACTS:
        metadata = request(f'actions/artifacts/{artifact_id}')
        require(metadata['name'] == name and not metadata['expired']
                and metadata['workflow_run']['id'] == PRIOR_RUN, 'PRIOR_NARRATION_ARTIFACT_MISMATCH')
        data = request(f'actions/artifacts/{artifact_id}/zip', binary=True)
        require(hashlib.sha256(data).hexdigest() == sha, 'PRIOR_NARRATION_ARTIFACT_HASH_MISMATCH')
        extract(data, DEST / directory)
        sources.append({'artifact_id': artifact_id, 'name': name, 'archive_sha256': sha})
    (DEST / JAR).write_bytes((DEST / 'source-jar' / JAR).read_bytes())
    shutil.copytree(DEST / 'prior-narration/prior-beta4-connected', DEST / 'prior-beta4-connected')
    verify()
    prior_files = {str(p.relative_to(DEST / 'prior-narration')): hashlib.sha256(p.read_bytes()).hexdigest()
                   for p in (DEST / 'prior-narration').rglob('*') if p.is_file()}
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'bytes': BYTES, 'sha256': SHA, 'version': '0.1.0-beta.4'},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': sources, 'prior_files': prior_files,
              'prior_narration': {'run_id': str(PRIOR_RUN), 'commit': PRIOR_COMMIT, 'rerun': False},
              'prior_connected_steps': 38, 'prior_original_connected_captures': 27,
              'emi': {'installed': False, 'reason': 'No exact already-approved binary/source/checksum established.'}}
    if os.environ.get('NOM_NARRATION_CLOSE_FIX') == 'true':
        failure_run, failure_commit = 46933614365, '53c1b5ab5aac816d42dc1ebb4dbd0de9d17b85ac'
        failure_sha = 'f98d312248e0bf6f9567ae145e4c8a6a22bb9b24a6938e0407cba935c5af377c'
        failed = request(f'actions/runs/{failure_run}')
        require(failed['head_sha'] == failure_commit and failed['status'] == 'completed'
                and failed['conclusion'] == 'failure', 'EXPECTED_BASELINE_FAILURE_UNAVAILABLE')
        metadata = request('actions/artifacts/15636045981')
        require(metadata['name'] == 'NomNomUwU-evidence' and not metadata['expired']
                and metadata['workflow_run']['id'] == failure_run, 'BASELINE_FAILURE_ARTIFACT_MISMATCH')
        data = request('actions/artifacts/15636045981/zip', binary=True)
        require(hashlib.sha256(data).hexdigest() == failure_sha, 'BASELINE_FAILURE_ARCHIVE_HASH_MISMATCH')
        extract(data, DEST / 'failure-source')
        failure_dest = DEST / 'beta4-close-failure'; failure_dest.mkdir()
        for name in ('results', 'audio', 'screenshots'):
            if (DEST / 'failure-source' / name).is_dir():
                shutil.copytree(DEST / 'failure-source' / name, failure_dest / name)
        for name in ('manifest.json', 'index.md'):
            shutil.copyfile(DEST / 'failure-source' / name, failure_dest / name)
        record['baseline_failure'] = {'run_id': str(failure_run), 'commit': failure_commit,
                                      'artifact_id': 15636045981, 'archive_sha256': failure_sha,
                                      'scope': 'Original beta.4 failed Escape-close test; incomplete runtime proof, not passing evidence',
                                      'nested_green_evidence_preserved_at': '../prior-narration',
                                      'files': {str(p.relative_to(failure_dest)): hashlib.sha256(p.read_bytes()).hexdigest()
                                                for p in failure_dest.rglob('*') if p.is_file()}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    print('NOMNOM_INTERRUPTION_INPUTS_VERIFIED retained_narration_run=' + str(PRIOR_RUN) + ' sha256=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO,
            'AUTHORIZED_HOSTED_REPOSITORY_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
