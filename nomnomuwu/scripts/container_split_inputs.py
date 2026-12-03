#!/usr/bin/env python3
"""Reuse the exact beta.6 archive and all prior originals; gate one ordinary container split gap."""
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
REUSE_RUN = 47031321148
REUSE_COMMIT = '73067f492afb4a4fa8716015205c97be9f6c9736'
PRIOR = 'prior-beta6-full-partner'
ARTIFACTS = [
    (15683307940, 'NomNomUwU-test-jar', '830eef56008a93c508e467feab39148943446546bae8066de01ff981a9e0a2ec', 'source-jar'),
    (15683818810, 'NomNomUwU-evidence', 'bd197fc8a25d2a4c81cde7940d95df715691bed7dd351cfd1fd357703d9b79ea', PRIOR),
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
        clients = [json.loads((path.parent / f'client-{role}-result.json').read_text()) for role in ('a', 'b')]
        equivalent = any(c.get('action') == 'interact' and c.get('ok')
                         and c.get('facts', {}).get('sneakState') is True
                         and c.get('facts', {}).get('useClicksIssued') == 1
                         and c.get('facts', {}).get('containerInventory', {}).get('remainderItems') == 1
                         and c.get('facts', {}).get('containerInventory', {}).get('allSlotsMatchExpectedTransaction') is True
                         for client in clients for c in client.get('commands', []))
        observations.append({'run_id': run, 'sha256': digest, 'same_candidate': digest == SHA,
                             'suite': server.get('suite'), 'container_native_split': equivalent,
                             'server_result': str(path.relative_to(previous))})
    require(any(o['run_id'] == str(REUSE_RUN) and o['same_candidate'] for o in observations),
            'EXACT_BETA6_PRIOR_FULL_PARTNER_PROOF_REQUIRED')
    require(not any(o['same_candidate'] and o['container_native_split'] for o in observations),
            'EXACT_BETA6_CONTAINER_PROOF_EXISTS_REVIEW_BEFORE_REPEATING')
    return {'status': 'exact-beta6-container-split-gap-confirmed', 'observations': observations,
            'prior_run_reused': str(REUSE_RUN), 'prior_checks_rerun': False,
            'reason': 'Exact beta.6 has Bread sharing and ordinary refusals but no native ordinary container-meal split with server and both client conservation proof. Reuse all previous evidence unchanged.'}


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'CONTAINER_SPLIT_HARNESS_IDENTITY_MISMATCH')
    require(record['production_jar'] == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and (DEST / JAR).stat().st_size == BYTES and sha(DEST / JAR) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / PRIOR / name) == digest, 'RETAINED_ORIGINAL_EVIDENCE_CHANGED')
    require(reconcile(DEST / PRIOR) == record['reconciliation'], 'CONTAINER_SPLIT_RECONCILIATION_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{REUSE_RUN}')
    require(run['head_sha'] == REUSE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'success',
            'GREEN_EXACT_BETA6_FULL_PARTNER_RUN_REQUIRED')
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
            and manifest['full_partner_result']['verified'] and manifest['harness_commit'] == REUSE_COMMIT
            and manifest['production_jar']['sha256'] == SHA, 'EXACT_BETA6_FULL_PARTNER_EVIDENCE_MISMATCH')
    files = {str(p.relative_to(previous)): sha(p) for p in sorted(previous.rglob('*')) if p.is_file()}
    require(len(files) == 358, 'COMPLETE_PREVIOUS_EVIDENCE_REQUIRED')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous), 'prior_files': files,
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'scope': 'One native successful ordinary vanilla bowl-meal split only if its unmodified runtime food properties satisfy existing support rules. Exactly one meal consumed, equal half nutrition, one bowl to giver, and both actual journals synchronized. No prior Bread, refusal, milestone, restart, UI or audio case repeated; no production or dependency change.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_CONTAINER_SPLIT_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_CONTAINER_SPLIT_BETA6') == 'true', 'AUTHORIZED_HOSTED_CONTAINER_SPLIT_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
