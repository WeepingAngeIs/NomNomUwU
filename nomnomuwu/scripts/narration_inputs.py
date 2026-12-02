#!/usr/bin/env python3
"""Reuse the exact approved beta.4 candidate and complete connected evidence."""
import hashlib
import json
import os
from pathlib import Path
import sys
from fetch_connected_inputs import REPO, request, extract

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'build/narration-inputs'
SOURCE_RUN = 46835293160
SOURCE_COMMIT = '1580f7e2c94e42e3b39373f05bcdbb8ae94f117d'
JAR = 'NomNomUwU-1.21.1-neoforge-0.1.0-beta.4.jar'
SHA = 'a74cb2f9e732e62ba6842b7b157c1f8de0bad2832b495012dee500a75bb2eca3'
BYTES = 131039
ARTIFACTS = [
    (15582815362, 'NomNomUwU-test-jar', 'a722586f4dd634eacd2b4cb8a46928a653d20fb250e6afd85fab921f415a7aeb', 'source-jar'),
    (15581064984, 'NomNomUwU-evidence', 'ebe4631a138b94824fab1f09ce48ab1123faffb68a2118760cdade55ff5a4dd2', 'prior-beta4-connected'),
]


def require(condition, code):
    if not condition:
        raise RuntimeError(code)


def verify():
    path = DEST / JAR
    require(path.stat().st_size == BYTES and hashlib.sha256(path.read_bytes()).hexdigest() == SHA,
            'EXACT_BETA4_INPUT_MISMATCH')
    prior = json.loads((DEST / 'prior-beta4-connected/manifest.json').read_text())
    require(prior['status'] == 'complete' and prior['run_id'] == str(SOURCE_RUN)
            and prior['harness_commit'] == SOURCE_COMMIT and prior['production_jar']['sha256'] == SHA
            and prior['connected_results']['passed_scenarios'] == 38, 'PRIOR_CONNECTED_PROOF_MISMATCH')
    return prior


def fetch():
    run = request(f'actions/runs/{SOURCE_RUN}')
    require(run['head_sha'] == SOURCE_COMMIT and run['status'] == 'completed'
            and run['conclusion'] == 'success', 'PRIOR_RUN_NOT_EXPECTED_GREEN')
    DEST.mkdir(parents=True, exist_ok=True)
    sources = []
    for artifact_id, name, sha, directory in ARTIFACTS:
        metadata = request(f'actions/artifacts/{artifact_id}')
        require(metadata['name'] == name and not metadata['expired']
                and metadata['workflow_run']['id'] == SOURCE_RUN, 'PRIOR_ARTIFACT_MISMATCH')
        data = request(f'actions/artifacts/{artifact_id}/zip', binary=True)
        require(hashlib.sha256(data).hexdigest() == sha, 'PRIOR_ARTIFACT_HASH_MISMATCH')
        extract(data, DEST / directory)
        sources.append({'artifact_id': artifact_id, 'name': name, 'archive_sha256': sha})
    (DEST / JAR).write_bytes((DEST / 'source-jar/libs' / JAR).read_bytes())
    verify()
    prior_files = {str(p.relative_to(DEST / 'prior-beta4-connected')): hashlib.sha256(p.read_bytes()).hexdigest()
                   for p in (DEST / 'prior-beta4-connected').rglob('*') if p.is_file()}
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'bytes': BYTES, 'sha256': SHA, 'version': '0.1.0-beta.4'},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': sources, 'prior_files': prior_files,
              'prior_connected_steps': 38, 'prior_original_captures': 27, 'prior_rerun': False,
              'emi': {'installed': False, 'reason': 'No exact already-approved binary/source/checksum established.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    print('NOMNOM_NARRATION_INPUTS_VERIFIED source_run=' + str(SOURCE_RUN) + ' sha256=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO,
            'AUTHORIZED_HOSTED_REPOSITORY_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
