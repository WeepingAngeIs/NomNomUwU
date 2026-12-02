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
FAILURE_RUN = 46994845321
FAILURE_COMMIT = '2732f0c57202ef242f67d98cd51193a75cdfcd1b'
FAILURE_DIR = 'rejoin-menu-entry-failure'
FAILURE_ARTIFACT = 15665972588
FAILURE_SHA = '1d70d2761e87ecbc6629c092cb4e183e25ea32757d319ab56b4f8617ec5d6310'
OBSERVATION_RUN = 46995799063
OBSERVATION_COMMIT = 'eb4861a8aaace58582fda4d7610e1620063cf0e1'
OBSERVATION_DIR = 'rejoin-menu-observation-failure'
OBSERVATION_ARTIFACT = 15666094567
OBSERVATION_SHA = 'a66f7aad6d749963a13a635b9d1bdc3a9f69fbde963f5646c98e5890314743db'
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
    for name, digest in record['prior_attempt']['files'].items():
        require(sha(DEST / FAILURE_DIR / name) == digest, 'FIRST_REJOIN_ATTEMPT_CHANGED')
    for name, digest in record['menu_observation_attempt']['files'].items():
        require(sha(DEST / OBSERVATION_DIR / name) == digest, 'SECOND_REJOIN_ATTEMPT_CHANGED')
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
    failed_run = request(f'actions/runs/{FAILURE_RUN}')
    require(failed_run['head_sha'] == FAILURE_COMMIT and failed_run['status'] == 'completed'
            and failed_run['conclusion'] == 'failure', 'KNOWN_MENU_ENTRY_FAILURE_RUN_REQUIRED')
    failed_meta = request(f'actions/artifacts/{FAILURE_ARTIFACT}')
    require(failed_meta['name'] == 'NomNomUwU-evidence' and not failed_meta['expired']
            and failed_meta['workflow_run']['id'] == FAILURE_RUN, 'FAILED_REJOIN_ARTIFACT_MISMATCH')
    raw = request(f'actions/artifacts/{FAILURE_ARTIFACT}/zip', binary=True)
    require(hashlib.sha256(raw).hexdigest() == FAILURE_SHA, 'FAILED_REJOIN_ARCHIVE_CHANGED')
    failed = DEST / FAILURE_DIR
    extract(raw, failed)
    failure = json.loads((failed / 'results/failure-b.json').read_text())
    failed_server = json.loads((failed / 'results/server-result.json').read_text())
    require(failure['action'] == 'native_disconnect' and failure['commandId'] == 2 and failure['step'] == 1
            and failure['reason'] == 'IllegalStateException: Escape must open the native pause menu'
            and failed_server['rejoin']['recipient_departures'] == 0
            and failed_server['rejoin']['recipient_rejoins'] == 0
            and failed_server['real_network_interactions'] == 0,
            'UNEXPECTED_REJOIN_FAILURE_REQUIRES_REVIEW')
    failed_files = {str(p.relative_to(failed)): sha(p) for p in sorted(failed.rglob('*'))
                    if p.is_file() and not str(p.relative_to(failed)).startswith(PRIOR + '/')}
    require(len(failed_files) == 12, 'COMPLETE_FIRST_REJOIN_ATTEMPT_REQUIRED')
    observed_run = request(f'actions/runs/{OBSERVATION_RUN}')
    require(observed_run['head_sha'] == OBSERVATION_COMMIT and observed_run['status'] == 'completed'
            and observed_run['conclusion'] == 'failure', 'KNOWN_MENU_OBSERVATION_FAILURE_REQUIRED')
    observed_meta = request(f'actions/artifacts/{OBSERVATION_ARTIFACT}')
    require(observed_meta['name'] == 'NomNomUwU-evidence' and not observed_meta['expired']
            and observed_meta['workflow_run']['id'] == OBSERVATION_RUN, 'MENU_OBSERVATION_ARTIFACT_MISMATCH')
    observed_raw = request(f'actions/artifacts/{OBSERVATION_ARTIFACT}/zip', binary=True)
    require(hashlib.sha256(observed_raw).hexdigest() == OBSERVATION_SHA, 'MENU_OBSERVATION_ARCHIVE_CHANGED')
    observed = DEST / OBSERVATION_DIR
    extract(observed_raw, observed)
    observed_failure = json.loads((observed / 'results/failure-b.json').read_text())
    observed_server = json.loads((observed / 'results/server-result.json').read_text())
    require(observed_failure['action'] == 'native_disconnect' and observed_failure['commandId'] == 2
            and observed_failure['step'] == 1
            and observed_failure['reason'] == 'IllegalStateException: Vanilla pause entry point must open the native menu'
            and observed_server['rejoin']['recipient_departures'] == 0
            and observed_server['rejoin']['recipient_rejoins'] == 0
            and observed_server['real_network_interactions'] == 0, 'UNEXPECTED_MENU_OBSERVATION_FAILURE')
    observed_files = {str(p.relative_to(observed)): sha(p) for p in sorted(observed.rglob('*'))
                      if p.is_file() and p.relative_to(observed).parts[0] not in (PRIOR, FAILURE_DIR)}
    require(len(observed_files) == 12, 'COMPLETE_SECOND_REJOIN_ATTEMPT_REQUIRED')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous), 'prior_files': files,
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'prior_attempt': {'run_id': str(FAILURE_RUN), 'commit': FAILURE_COMMIT, 'directory': FAILURE_DIR,
                                'artifact_id': FAILURE_ARTIFACT, 'archive_sha256': FAILURE_SHA, 'status': 'failure',
                                'reason': failure['reason'], 'recipient_departures': 0, 'recipient_rejoins': 0,
                                'files': failed_files, 'shared_retained_subtree': '../' + PRIOR,
                                'fix': 'Open the actual vanilla pause menu through Minecraft.pauseGame(false), then activate its real Disconnect button with Tab/Enter. No connection-handler invocation or production change.'},
              'menu_observation_attempt': {'run_id': str(OBSERVATION_RUN), 'commit': OBSERVATION_COMMIT,
                                'directory': OBSERVATION_DIR, 'artifact_id': OBSERVATION_ARTIFACT,
                                'archive_sha256': OBSERVATION_SHA, 'status': 'failure',
                                'reason': observed_failure['reason'], 'recipient_departures': 0, 'recipient_rejoins': 0,
                                'files': observed_files,
                                'shared_retained_subtrees': {PRIOR: '../' + PRIOR, FAILURE_DIR: '../' + FAILURE_DIR},
                                'fix': 'Observe and activate actual native menu controls instead of hard-coded runtime simple names; guard the fixture driver against render re-entry and record exact observed screens. All connection and preference assertions remain.'},
              'scope': 'One native recipient opt-out; vanilla pause-menu entry point plus native Disconnect; same-identity native Join Server and fresh agreeing OFF book. Observer remains connected; no meal attempt.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_REJOIN_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_REJOIN_BETA6') == 'true', 'AUTHORIZED_HOSTED_REJOIN_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
