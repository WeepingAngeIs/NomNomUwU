#!/usr/bin/env python3
"""Reuse exact beta.6 and the completed UI sequence; only the world probe is new."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
from fetch_connected_inputs import REPO, request, extract
from narration_inputs import DEST, require

SOURCE_RUN = 46939868842
SOURCE_COMMIT = 'a204225a735dfd34856cd4ecf87abc679a27674a'
JAR = 'NomNomUwU-1.21.1-neoforge-0.1.0-beta.6.jar'
SHA = 'de609a8b24938c486ce93e09aed165650acc8e58dc4d77b7df8de685f0379879'
BYTES = 131154
ARTIFACTS = [
    (15637872283, 'NomNomUwU-test-jar', 'f6e7674194ee68bc748bc9a234bb03ae6621339f2ff783d2f5f00729d84f7dd5', 'source-jar'),
    (15640066962, 'NomNomUwU-evidence', '9a4ae90209403dd8d58dbf3741d61cd687bc0442617fe3fc32419ffed9415e4f', 'prior-world-view'),
]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify():
    record = json.loads((DEST / 'input-provenance.json').read_text())
    require(record['repository'] == REPO and record['commit'] == os.environ['GITHUB_SHA']
            and record['run_id'] == os.environ['GITHUB_RUN_ID'] and record['rebuilt'] is False,
            'WORLD_PROBE_HARNESS_SOURCE_MISMATCH')
    candidate = record['production_jar']; path = DEST / JAR
    require(candidate == {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA}
            and path.stat().st_size == BYTES and sha(path) == SHA, 'EXACT_BETA6_REUSE_REQUIRED')
    source = record['production_source']
    require(source['commit'] == SOURCE_COMMIT and source['run_id'] == str(SOURCE_RUN)
            and source['reused_without_rebuild'], 'BETA6_PRODUCTION_SOURCE_MISMATCH')
    for name, digest in record['prior_files'].items():
        require(sha(DEST / 'prior-world-view' / name) == digest, 'ORIGINAL_SOURCE_EVIDENCE_CHANGED')
    return record


def fetch():
    run = request(f'actions/runs/{SOURCE_RUN}')
    require(run['head_sha'] == SOURCE_COMMIT and run['status'] == 'completed' and run['conclusion'] == 'failure',
            'EXPECTED_PARTIAL_SOURCE_RUN_UNAVAILABLE')
    DEST.mkdir(parents=True, exist_ok=True); sources = []
    for artifact_id, name, digest, directory in ARTIFACTS:
        metadata = request(f'actions/artifacts/{artifact_id}')
        require(metadata['name'] == name and not metadata['expired']
                and metadata['workflow_run']['id'] == SOURCE_RUN, 'SOURCE_ARTIFACT_MISMATCH')
        data = request(f'actions/artifacts/{artifact_id}/zip', binary=True)
        require(hashlib.sha256(data).hexdigest() == digest, 'SOURCE_ARCHIVE_HASH_MISMATCH')
        extract(data, DEST / directory)
        sources.append({'artifact_id': artifact_id, 'name': name, 'archive_sha256': digest})
    source = DEST / 'source-jar/narration-inputs' / JAR
    require(source.stat().st_size == BYTES and sha(source) == SHA, 'SOURCE_BETA6_JAR_CHANGED')
    shutil.copyfile(source, DEST / JAR)
    previous = DEST / 'prior-world-view'
    manifest = json.loads((previous / 'manifest.json').read_text())
    require(manifest['status'] == 'incomplete' and manifest['runtime_verified']
            and manifest['harness_commit'] == SOURCE_COMMIT and manifest['production_jar']['sha256'] == SHA,
            'SOURCE_SCOPE_MISMATCH')
    require(set(manifest['issues']) == {'Workflow step did not pass: pixels', 'Workflow step did not pass: jar_audit',
                                       'Missing successful world-pixel-result'}, 'UNEXPECTED_SOURCE_FAILURE')
    client = json.loads((previous / 'results/client-result.json').read_text())
    supervisor = json.loads((previous / 'results/supervisor-result.json').read_text())
    require(client['status'] == supervisor['status'] == 'passed' and client['worldViewMode']
            and len(client['captures']) == 22 and len(supervisor['commands']) == 33
            and supervisor['production_bytes_unchanged_after_run'], 'COMPLETED_SOURCE_INPUT_RESULTS_REQUIRED')
    for role in ('client', 'server'):
        proof = json.loads((previous / f'results/runtime-{role}.json').read_text())
        require(proof['complete'] and proof['production_jar']['sha256'] == SHA
                and proof['harness_source']['commit'] == SOURCE_COMMIT, 'SOURCE_PACKAGED_RUNTIME_INCOMPLETE')
    audit = json.loads((previous / 'results/world-view-audit.json').read_text())
    require(audit['status'] == 'passed' and audit['candidate_sha256'] == SHA
            and audit['narration_removed_method_unchanged'] and audit['page_turn_bytecode_unchanged'],
            'SOURCE_CLEANUP_OR_MOTION_AUDIT_INCOMPLETE')
    shutil.copyfile(previous / 'results/world-view-audit.json', DEST / 'world-view-audit.json')
    record = {'repository': REPO, 'commit': os.environ['GITHUB_SHA'], 'run_id': os.environ['GITHUB_RUN_ID'],
              'rebuilt': False, 'only_world_view_and_version_changed': True,
              'production_jar': {'file': JAR, 'version': '0.1.0-beta.6', 'bytes': BYTES, 'sha256': SHA},
              'production_source': {'repository': REPO, 'commit': SOURCE_COMMIT, 'run_id': str(SOURCE_RUN),
                                    'reused_without_rebuild': True},
              'artifacts': sources, 'prior_native_sequence_rerun': False,
              'prior_evidence': {'run_id': str(SOURCE_RUN), 'commit': SOURCE_COMMIT, 'directory': 'prior-world-view',
                                 'overall_conclusion': 'failure', 'native_sequence': 'passed', 'captures': 22, 'commands': 33,
                                 'failed_gate': 'Unstable camera/vanilla overlays in pixel-control comparison'},
              'prior_files': {str(p.relative_to(previous)): sha(p) for p in previous.rglob('*') if p.is_file()},
              'emi': {'installed': False, 'reason': 'Exact approved binary/source/checksum unavailable.'}}
    (DEST / 'input-provenance.json').write_text(json.dumps(record, indent=2) + '\n')
    verify(); print('NOMNOM_WORLD_PROBE_INPUTS_VERIFIED exact_beta6_sha=' + SHA)


if __name__ == '__main__':
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == REPO
            and os.environ.get('NOM_WORLD_PROBE') == 'true', 'AUTHORIZED_HOSTED_WORLD_PROBE_REQUIRED')
    require(len(sys.argv) == 2 and sys.argv[1] in {'fetch', 'verify'}, 'EXPECTED_FETCH_OR_VERIFY')
    fetch() if sys.argv[1] == 'fetch' else verify()
