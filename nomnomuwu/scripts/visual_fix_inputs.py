#!/usr/bin/env python3
"""Preserve approved beta.3 evidence and bind a narrowly changed hosted candidate."""
import hashlib
import json
import os
from pathlib import Path
import re
import sys
import zipfile

from fetch_connected_inputs import REPO, request, extract

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "build/connected-inputs"
PRIOR_RUN = 46809339604
PRIOR_COMMIT = "254337662d40bb0574cfc083893ff494a79ab49e"
PRIOR_PRODUCTION_COMMIT = "f31c4f260408174974a97be2b52fefbd4d196582"
PRIOR_SHA = "57d5e88ed0076ed64ecde48ad905c8162b7c9c20ad15f157c4bafa2797cd6c1a"
PRIOR_JAR = "NomNomUwU-1.21.1-neoforge-0.1.0-beta.3.jar"
VERSION = "0.1.0-beta.4"
JAR = f"NomNomUwU-1.21.1-neoforge-{VERSION}.jar"
ARTIFACTS = [
    (15569314693, "NomNomUwU-test-jar", "bf21f013066a6c1f1ac6e8ff7b4ffd18260eb2053edfb4e71601fcf5e63e65eb", "prior-beta3-jar"),
    (15569304681, "NomNomUwU-evidence", "ed3635cab55180b0039a795ce4da266d5caa4df5099f52672c517457b2c2adb2", "prior-beta3-connected"),
]


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def fetch_prior():
    run = request(f"actions/runs/{PRIOR_RUN}")
    require(run["head_sha"] == PRIOR_COMMIT and run["status"] == "completed"
            and run["conclusion"] == "success", "Prior connected run identity or status mismatch")
    DEST.mkdir(parents=True, exist_ok=True)
    sources = []
    for artifact_id, name, sha, directory in ARTIFACTS:
        metadata = request(f"actions/artifacts/{artifact_id}")
        require(metadata["name"] == name and not metadata["expired"]
                and metadata["workflow_run"]["id"] == PRIOR_RUN, "Prior artifact metadata mismatch")
        data = request(f"actions/artifacts/{artifact_id}/zip", binary=True)
        require(hashlib.sha256(data).hexdigest() == sha, "Prior artifact archive hash mismatch")
        extract(data, DEST / directory)
        sources.append({"artifact_id": artifact_id, "name": name, "archive_sha256": sha})
    baseline = DEST / "prior-beta3-jar" / PRIOR_JAR
    require(baseline.stat().st_size == 128750 and hashlib.sha256(baseline.read_bytes()).hexdigest() == PRIOR_SHA,
            "Prior production archive mismatch")
    previous = json.loads((DEST / "prior-beta3-connected/manifest.json").read_text())
    require(previous["status"] == "complete" and previous["harness_commit"] == PRIOR_COMMIT
            and previous["run_id"] == str(PRIOR_RUN)
            and previous["production_jar"]["sha256"] == PRIOR_SHA, "Prior connected evidence mismatch")
    record = {"repository": REPO, "run_id": str(PRIOR_RUN), "commit": PRIOR_COMMIT,
              "production_commit": PRIOR_PRODUCTION_COMMIT, "production_sha256": PRIOR_SHA,
              "artifacts": sources, "rerun": False,
              "known_visual_findings": ["Inconsistent hunger-fill contrast", "Together explanation text clipping"]}
    (DEST / "prior-provenance.json").write_text(json.dumps(record, indent=2) + "\n")
    print("NOMNOM_PRIOR_CONNECTED_EVIDENCE_VERIFIED run=" + str(PRIOR_RUN))


def fingerprint():
    prior = json.loads((DEST / "prior-provenance.json").read_text())
    audit = json.loads((ROOT / "build/libs/provenance.json").read_text())
    require(audit["file"] == JAR and audit["version"] == VERSION
            and audit["commit"] == os.environ["GITHUB_SHA"] and audit["run_id"] == os.environ["GITHUB_RUN_ID"],
            "Candidate audit identity mismatch")
    candidate = ROOT / "build/libs" / JAR
    require(candidate.stat().st_size == audit["bytes"]
            and hashlib.sha256(candidate.read_bytes()).hexdigest() == audit["sha256"], "Candidate audit hash mismatch")
    baseline = DEST / "prior-beta3-jar" / PRIOR_JAR
    require(hashlib.sha256(baseline.read_bytes()).hexdigest() == PRIOR_SHA, "Baseline changed before comparison")
    with zipfile.ZipFile(baseline) as old, zipfile.ZipFile(candidate) as new:
        old_names = {v.filename for v in old.infolist() if not v.is_dir()}
        new_names = {v.filename for v in new.infolist() if not v.is_dir()}
        changed = sorted(name for name in old_names | new_names
                         if name not in old_names or name not in new_names or old.read(name) != new.read(name))
        allowed_metadata = {"META-INF/MANIFEST.MF", "META-INF/neoforge.mods.toml"}
        allowed_class = r"dev/anya/nomnomuwu/client/(?:NomClient|NomJournalScreen)(?:\$[A-Za-z0-9_]+)?\.class"
        require(changed and all(name in allowed_metadata or re.fullmatch(allowed_class, name) for name in changed),
                "Candidate changed an entry outside the two authorized client fixes and version metadata")
        require(any("NomClient.class" in name for name in changed)
                and any("NomJournalScreen.class" in name for name in changed), "Both visual fixes must be packaged")
        unchanged = len((old_names & new_names) - set(changed))
    identity = {key: audit[key] for key in ("file", "bytes", "sha256", "version")}
    record = {"repository": REPO, "run_id": audit["run_id"], "commit": audit["commit"],
              "production_jar": identity, "rebuilt": True, "prior_evidence": prior,
              "unchanged_gameplay": {"baseline_sha256": PRIOR_SHA, "unchanged_entries": unchanged,
                                     "changed_entries": changed, "only_authorized_client_entries_changed": True},
              "emi": {"installed": False, "reason": "Exact approved dependency identity unavailable."}}
    (DEST / "input-provenance.json").write_text(json.dumps(record, indent=2) + "\n")
    print("NOMNOM_VISUAL_CANDIDATE_BOUND sha256=" + audit["sha256"] + " unchanged_entries=" + str(unchanged))


if __name__ == "__main__":
    require(os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("GITHUB_REPOSITORY") == REPO,
            "Visual-fix preparation is restricted to the authorized hosted repository")
    require(len(sys.argv) == 2 and sys.argv[1] in {"fetch", "fingerprint"}, "Expected fetch or fingerprint")
    fetch_prior() if sys.argv[1] == "fetch" else fingerprint()
