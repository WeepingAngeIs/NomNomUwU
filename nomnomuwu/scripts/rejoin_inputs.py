#!/usr/bin/env python3
"""Reconcile recipient reconnect coverage and reuse the exact approved beta.6 archive."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
from fetch_connected_inputs import REPO, request, extract
from meal_share_inputs import SOURCE_RUN, SOURCE_COMMIT, JAR, SHA, BYTES, require, sha

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'build/connected-inputs'
REUSE_RUN = 46991789010
REUSE_COMMIT = '59dfdf6cb709f0706f0b2e7ed2f4b6d2c0df40fa'
PRIOR = 'prior-beta6-optout'
ARTIFACTS = [
    (15664643551, 'NomNomUwU-test-jar', '2278a3fa6ccc25832864e6da60e159e581bf9f1276c174d6b4fa09802351af0b', 'source-jar'),
    (15664449004, 'NomNomUwU-evidence', '147c7f96c103fcd8057c57f1daac40c24d1615f283a0a0ed4b63f1ed25ae23dd', PRIOR),
]


def reconcile(previous):
    observations = []
    for path in sorted(previous.rglob('server-result.json')):
        server = json.loads(path.read_text())
        if server.get('status') != 'passed' or server.get('clients') != 2:
            continue
        proofs = [json.loads((path.parent / f'runtime-{role}.json').read_text()) for role in ('server', 'a', 'b')]
        digest, run = proofs[0]['production_jar']['sha256'], proofs[0]['harness_source']['run_id']
        require(all(p.get('complete') and p['production_jar']['sha256'] == digest
                    and p['harness_source']['run_id'] == run for p in proofs), 'RETAINED_RUNTIME_BINDING_MISMATCH')
        cases = [s['scenario'] for s in server.get('scenarios', []) if s.get('status') == 'passed'
                 and any(word in s.get('scenario', '').lower() for word in ('disconnect', 'rejoin', 'reconnect'))]
        observations.append({'run_id': run, 'sha256': digest, 'same_candidate': digest == SHA,
                             'connection_scenarios': cases, 'server_result': str(path.relative_to(previous))})
    require(any(o['run_id'] == str(REUSE_RUN) and o['same_candidate'] for o in observations),
            'EXACT_BETA6_OPTOUT_EVIDENCE_REQUIRED')
    require(not any(o['same_candidate'] and o['connection_scenarios'] for o in observations),
            'EXACT_BETA6_RECONNECT_EVIDENCE_EXISTS_DO_NOT_REPEAT')
    return {'status': 'exact-beta6-recipient-rejoin-gap-confirmed', 'observations': observations,
            'prior_run_reused': str(REUSE_RUN), 'prior_checks_rerun': False,
            'reason': 'Exact beta.6 meal, cookbook and ordinary refusal evidence contains no recipient disconnect/rejoin.'}


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'REJOIN_HARNESS_IDENTITY_MISMATCH')
    require(record['production_jar'] == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and (DEST / JAR).stat().st_size == BYTES and sha(DEST / JAR) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / PRIOR / name) == digest, 'RETAINED_ORIGINAL_EVIDENCE_CHANGED')
    require(reconcile(DEST / PRIOR) == record['reconciliation'], 'REJOIN_RECONCILIATION_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{REUSE_RUN}')
    require(run['head_sha'] == REUSE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'success',
            'GREEN_EXACT_BETA6_OPTOUT_RUN_REQUIRED')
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
            and manifest['optout_result']['verified'] and manifest['harness_commit'] == REUSE_COMMIT
            and manifest['production_jar']['sha256'] == SHA, 'EXACT_BETA6_OPTOUT_EVIDENCE_MISMATCH')
    files = {str(p.relative_to(previous)): sha(p) for p in sorted(previous.rglob('*')) if p.is_file()}
    require(len(files) == 256, 'COMPLETE_PREVIOUS_EVIDENCE_REQUIRED')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous), 'prior_files': files,
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'scope': 'One native recipient opt-out, normal Disconnect, same-identity native Join Server and fresh agreeing OFF book; observer remains connected. No meal attempt.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_REJOIN_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_REJOIN_BETA6') == 'true', 'AUTHORIZED_HOSTED_REJOIN_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
