#!/usr/bin/env python3
"""Reuse beta.6 and reconcile ordinary unique-food milestone coverage before launch."""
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
REUSE_RUN = 46996834126
REUSE_COMMIT = '1be8079b749cf40272512caa8f4f6ee9010750ac'
PRIOR = 'prior-beta6-rejoin'
ARTIFACTS = [
    (15666219087, 'NomNomUwU-test-jar', '6db6e1f84e7778260a222ec60038d7c3dc8e83969890051cefcb8382bbb3e222', 'source-jar'),
    (15666163923, 'NomNomUwU-evidence', '52c3f9e491be087f3b9cb24eca0ca6c4e6a83b260959eb09f9bb22dedd54a653', PRIOR),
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
        cases = server.get('scenarios', [])
        maximum = max((s.get(role, {}).get('bonus_hearts', 0) for s in cases for role in ('a', 'b')), default=0)
        unique = max((s.get(role, {}).get('distinct_foods', 0) for s in cases for role in ('a', 'b')), default=0)
        observations.append({'run_id': run, 'sha256': digest, 'same_candidate': digest == SHA,
                             'maximum_bonus_hearts': maximum, 'maximum_unique_foods': unique,
                             'ordinary_consumptions': server.get('ordinary_consumption_count', 0),
                             'server_result': str(path.relative_to(previous))})
    require(any(o['run_id'] == str(REUSE_RUN) and o['same_candidate'] for o in observations),
            'EXACT_BETA6_REJOIN_EVIDENCE_REQUIRED')
    require(not any(o['same_candidate'] and o['maximum_bonus_hearts'] > 0 for o in observations),
            'EXACT_BETA6_REWARD_EVIDENCE_EXISTS_REVIEW_BEFORE_REPEATING')
    return {'status': 'exact-beta6-ordinary-milestone-gap-confirmed', 'observations': observations,
            'prior_run_reused': str(REUSE_RUN), 'prior_checks_rerun': False,
            'reason': 'Exact beta.6 connected gameplay reaches at most one unique food and zero bonus hearts; older beta.3/beta.4 rewards retain their different digests.'}


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'MILESTONE_HARNESS_IDENTITY_MISMATCH')
    require(record['production_jar'] == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and (DEST / JAR).stat().st_size == BYTES and sha(DEST / JAR) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / PRIOR / name) == digest, 'RETAINED_ORIGINAL_EVIDENCE_CHANGED')
    require(reconcile(DEST / PRIOR) == record['reconciliation'], 'MILESTONE_RECONCILIATION_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{REUSE_RUN}')
    require(run['head_sha'] == REUSE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'success',
            'GREEN_EXACT_BETA6_REJOIN_RUN_REQUIRED')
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
            and manifest['rejoin_result']['verified'] and manifest['harness_commit'] == REUSE_COMMIT
            and manifest['production_jar']['sha256'] == SHA, 'EXACT_BETA6_REJOIN_EVIDENCE_MISMATCH')
    files = {str(p.relative_to(previous)): sha(p) for p in sorted(previous.rglob('*')) if p.is_file()}
    require(len(files) == 296, 'COMPLETE_PREVIOUS_EVIDENCE_REQUIRED')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': artifacts, 'reconciliation': reconcile(previous), 'prior_files': files,
              'prior_evidence': {'directory': PRIOR, 'run_id': str(REUSE_RUN), 'commit': REUSE_COMMIT, 'rerun': False},
              'scope': 'One default unique-food milestone through five native self-eating completions: Bread, Apple, repeated Bread, Carrot, repeated Carrot. Server and actual journal/HUD must agree; no settings, reward, UI, cooperative or preference change.',
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify()
    print('NOMNOM_MILESTONE_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_MILESTONE_BETA6') == 'true', 'AUTHORIZED_HOSTED_MILESTONE_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
