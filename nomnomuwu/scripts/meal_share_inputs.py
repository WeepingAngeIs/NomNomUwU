#!/usr/bin/env python3
"""Reconcile retained two-client proof, then reuse the exact packaged beta.6."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
from fetch_connected_inputs import REPO, request, extract

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'build/connected-inputs'
SOURCE_RUN = 46939868842
SOURCE_COMMIT = 'a204225a735dfd34856cd4ecf87abc679a27674a'
REUSE_RUN = 46946982722
REUSE_COMMIT = '62af701d6513f8a4cca56e5956fe860ae2863c96'
JAR = 'NomNomUwU-1.21.1-neoforge-0.1.0-beta.6.jar'
SHA = 'de609a8b24938c486ce93e09aed165650acc8e58dc4d77b7df8de685f0379879'
BYTES = 131154
PRIOR = 'prior-beta6-cookbook'
ARTIFACTS = [
    (15643425836, 'NomNomUwU-test-jar', '01f7d8393ea112bddc3b00a3989e0f6a4e8a0ccadb09e818d766d9e935e2ab5a', 'source-jar'),
    (15641792775, 'NomNomUwU-evidence', '0092dc8658ac8f0af19a455f6e8fe19dfbfde6c760fc28c33b336850430e042d', PRIOR),
]


def require(condition, code):
    if not condition:
        raise RuntimeError(code)


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def reconcile(previous):
    historical = []
    for path in sorted(previous.rglob('server-result.json')):
        server = json.loads(path.read_text())
        if server.get('status') != 'passed' or server.get('clients') != 2:
            continue
        proofs = [json.loads((path.parent / f'runtime-{role}.json').read_text()) for role in ('server', 'a', 'b')]
        require(all(p['complete'] for p in proofs), 'PRIOR_TWO_CLIENT_RUNTIME_INCOMPLETE')
        digest = proofs[0]['production_jar']['sha256']
        run = proofs[0]['harness_source']['run_id']
        require(all(p['production_jar']['sha256'] == digest and p['harness_source']['run_id'] == run for p in proofs),
                'PRIOR_TWO_CLIENT_IDENTITY_DISAGREES')
        historical.append({'run_id': run, 'sha256': digest, 'server_result': str(path.relative_to(previous)),
                           'same_candidate': digest == SHA, 'status': 'passed'})
    require(any(p['run_id'] == '46835293160' and p['sha256'] ==
                'a74cb2f9e732e62ba6842b7b157c1f8de0bad2832b495012dee500a75bb2eca3' for p in historical),
            'EXPECTED_RETAINED_BETA4_TWO_CLIENT_PROOF_MISSING')
    require(not any(p['same_candidate'] for p in historical), 'SAME_DIGEST_TWO_CLIENT_PROOF_EXISTS_DO_NOT_REPEAT')
    return {'status': 'exact-beta6-two-client-gap-confirmed', 'prior_two_client_runs': historical,
            'reason': 'Prior two-client meal proofs use beta.3/beta.4 archives; exact beta.6 cookbook proof has one client.',
            'passing_beta6_cookbook_run': str(REUSE_RUN), 'passing_cookbook_checks_rerun': False}


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'MEAL_SHARE_HARNESS_IDENTITY_MISMATCH')
    require(record['production_jar'] == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and (DEST / JAR).stat().st_size == BYTES and sha(DEST / JAR) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / PRIOR / name) == digest, 'RETAINED_ORIGINAL_EVIDENCE_CHANGED')
    require(reconcile(DEST / PRIOR) == record['reconciliation'], 'RECONCILIATION_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{REUSE_RUN}')
    require(run['head_sha'] == REUSE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'success',
            'EXACT_GREEN_COOKBOOK_SOURCE_REQUIRED')
    require(not (DEST / 'input-provenance.json').exists(), 'FRESH_DISPOSABLE_INPUT_DIRECTORY_REQUIRED')
    DEST.mkdir(parents=True, exist_ok=True)
    artifacts = []
    for artifact_id, name, digest, directory in ARTIFACTS:
        metadata = request(f'actions/artifacts/{artifact_id}')
        require(metadata['name'] == name and not metadata['expired']
                and metadata['workflow_run']['id'] == REUSE_RUN, 'SOURCE_ARTIFACT_MISMATCH')
        raw = request(f'actions/artifacts/{artifact_id}/zip', binary=True)
        require(hashlib.sha256(raw).hexdigest() == digest, 'SOURCE_ARCHIVE_HASH_MISMATCH')
        extract(raw, DEST / directory)
        artifacts.append({'artifact_id': artifact_id, 'name': name, 'archive_sha256': digest, 'run_id': str(REUSE_RUN)})
    require((DEST / 'source-jar' / JAR).stat().st_size == BYTES and sha(DEST / 'source-jar' / JAR) == SHA,
            'SOURCE_PACKAGED_BETA6_MISMATCH')
    shutil.copyfile(DEST / 'source-jar' / JAR, DEST / JAR)
    previous = DEST / PRIOR
    manifest = json.loads((previous / 'manifest.json').read_text())
    require(manifest['status'] == 'complete' and manifest['runtime_verified'] and not manifest['issues']
            and manifest['harness_commit'] == REUSE_COMMIT and manifest['production_jar']['sha256'] == SHA,
            'GREEN_COOKBOOK_EVIDENCE_MISMATCH')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous),
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'prior_files': {str(p.relative_to(previous)): sha(p) for p in sorted(previous.rglob('*')) if p.is_file()},
              'scope': 'One ordinary shared bread via natural player targeting and sneak/use; two real clients and journals.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_MEAL_SHARE_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_SHARE_BETA6') == 'true', 'AUTHORIZED_HOSTED_MEAL_SHARE_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
