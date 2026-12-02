#!/usr/bin/env python3
"""Reuse exact beta.6 and reconcile the missing rejected-meal boundary before testing."""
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
REUSE_RUN = 46986693785
REUSE_COMMIT = '5d52e537415e9a7380c118562579cff15792ccb5'
PRIOR = 'prior-beta6-meal-share'
FAILURE_RUN = 46991035903
FAILURE_COMMIT = 'ea8ceb1e552923408ce460a2718cb1b4f4eab97a'
FAILURE_DIR = 'fixture-assertion-failure'
FAILURE_ARTIFACT = 15665080779
FAILURE_SHA = '6016a1d990e13736c2a64797c08b098dcbf29229bbd2e0f86f9bb56568c213df'
ARTIFACTS = [
    (15663821971, 'NomNomUwU-test-jar', '2e2dfc9696caf983f48828e62ce3ae2dc50a35fed40ed2030828e38d301bd65a', 'source-jar'),
    (15662182163, 'NomNomUwU-evidence', 'f6aa7da1298720ff701150d6103aa724800879195f58f7df20b44a3250a1d10f', PRIOR),
]


def reconcile(previous):
    observations = []
    for path in sorted(previous.rglob('server-result.json')):
        server = json.loads(path.read_text())
        if server.get('status') != 'passed' or server.get('clients') != 2:
            continue
        proofs = [json.loads((path.parent / f'runtime-{role}.json').read_text()) for role in ('server', 'a', 'b')]
        require(all(p['complete'] for p in proofs), 'RETAINED_TWO_CLIENT_PROOF_INCOMPLETE')
        digest, run = proofs[0]['production_jar']['sha256'], proofs[0]['harness_source']['run_id']
        require(all(p['production_jar']['sha256'] == digest and p['harness_source']['run_id'] == run for p in proofs),
                'RETAINED_TWO_CLIENT_IDENTITIES_DISAGREE')
        rejected = [s['scenario'] for s in server.get('scenarios', []) if s.get('status') == 'passed'
                    and 'opt-out' in s.get('scenario', '') and ('reject' in s['scenario'])]
        observations.append({'run_id': run, 'sha256': digest, 'same_candidate': digest == SHA,
                             'rejected_meal_scenarios': rejected, 'server_result': str(path.relative_to(previous))})
    require(any(o['run_id'] == str(REUSE_RUN) and o['same_candidate'] for o in observations),
            'EXACT_BETA6_POSITIVE_MEAL_PROOF_MISSING')
    require(any(o['run_id'] == '46835293160' and o['rejected_meal_scenarios'] and not o['same_candidate'] for o in observations),
            'RETAINED_APPROVED_OPTOUT_BEHAVIOR_MISSING')
    require(not any(o['same_candidate'] and o['rejected_meal_scenarios'] for o in observations),
            'EXACT_BETA6_OPTOUT_PROOF_EXISTS_DO_NOT_REPEAT')
    return {'status': 'exact-beta6-recipient-optout-gap-confirmed', 'observations': observations,
            'positive_meal_run_reused': str(REUSE_RUN), 'positive_meal_rerun': False,
            'reason': 'Exact beta.6 proves the successful meal; rejected opt-out meals are proven only on older digests.'}


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'OPTOUT_HARNESS_IDENTITY_MISMATCH')
    require(record['production_jar'] == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and (DEST / JAR).stat().st_size == BYTES and sha(DEST / JAR) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / PRIOR / name) == digest, 'RETAINED_ORIGINAL_EVIDENCE_CHANGED')
    for name, digest in record['prior_attempt']['files'].items():
        require(sha(DEST / FAILURE_DIR / name) == digest, 'ORIGINAL_FAILED_ATTEMPT_CHANGED')
    require(reconcile(DEST / PRIOR) == record['reconciliation'], 'OPTOUT_RECONCILIATION_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{REUSE_RUN}')
    require(run['head_sha'] == REUSE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'success',
            'GREEN_EXACT_BETA6_MEAL_RUN_REQUIRED')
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
            and manifest['meal_result']['verified'] and manifest['harness_commit'] == REUSE_COMMIT
            and manifest['production_jar']['sha256'] == SHA, 'EXACT_BETA6_MEAL_EVIDENCE_MISMATCH')
    failed_run = request(f'actions/runs/{FAILURE_RUN}')
    require(failed_run['head_sha'] == FAILURE_COMMIT and failed_run['status'] == 'completed'
            and failed_run['conclusion'] == 'failure', 'KNOWN_FIXTURE_ASSERTION_RUN_REQUIRED')
    failed_meta = request(f'actions/artifacts/{FAILURE_ARTIFACT}')
    require(failed_meta['name'] == 'NomNomUwU-evidence' and not failed_meta['expired']
            and failed_meta['workflow_run']['id'] == FAILURE_RUN, 'FAILED_ATTEMPT_ARTIFACT_MISMATCH')
    failed_raw = request(f'actions/artifacts/{FAILURE_ARTIFACT}/zip', binary=True)
    require(hashlib.sha256(failed_raw).hexdigest() == FAILURE_SHA, 'FAILED_ATTEMPT_ARCHIVE_CHANGED')
    failed = DEST / FAILURE_DIR
    extract(failed_raw, failed)
    failure = json.loads((failed / 'results/failure-b.json').read_text())
    require(failure['action'] == 'toggle_feeding' and failure['commandId'] == 3
            and failure['reason'] == 'IllegalStateException: Rejected meal must leave the Tried and Together book progress empty',
            'UNEXPECTED_PRIOR_FAILURE_REQUIRES_REVIEW')
    for role in ('a', 'b'):
        client = json.loads((failed / f'results/client-{role}-result.json').read_text())
        require(not any(c['action'] == 'interact' for c in client['commands']), 'PRIOR_ATTEMPT_ALREADY_REACHED_MEAL_CHECK')
    # Retain original failed-run diagnostics/captures without duplicating the shared 224-file green subtree.
    failed_files = {str(p.relative_to(failed)): sha(p) for p in sorted(failed.rglob('*'))
                    if p.is_file() and not str(p.relative_to(failed)).startswith(PRIOR + '/')}
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous),
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'prior_attempt': {'run_id': str(FAILURE_RUN), 'commit': FAILURE_COMMIT, 'directory': FAILURE_DIR,
                                'artifact_id': FAILURE_ARTIFACT, 'archive_sha256': FAILURE_SHA, 'status': 'failure',
                                'reason': failure['reason'], 'meal_attempted': False, 'files': failed_files,
                                'fix': 'Tried has zero food rows; Together has ten existing help/achievement rows. Correct only the fixture assertion.',
                                'shared_retained_subtree': '../' + PRIOR},
              'prior_files': {str(p.relative_to(previous)): sha(p) for p in sorted(previous.rglob('*')) if p.is_file()},
              'scope': 'Recipient opts out through native book controls, then one ordinary bread feeding attempt; compare both clients and server for no consumption, fullness, discovery or rewards.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_OPTOUT_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_OPTOUT_BETA6') == 'true', 'AUTHORIZED_HOSTED_OPTOUT_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
