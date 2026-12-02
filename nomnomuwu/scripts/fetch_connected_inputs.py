#!/usr/bin/env python3
"""Reuse only exact green beta.3 artifacts; no rebuild, new dependencies or accounts."""
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import urllib.parse
import urllib.request
import zipfile

REPO = "WeepingAngeIs/NomNomUwU"
RUN = 46535644330
COMMIT = "f31c4f260408174974a97be2b52fefbd4d196582"
JAR = "NomNomUwU-1.21.1-neoforge-0.1.0-beta.3.jar"
SHA = "57d5e88ed0076ed64ecde48ad905c8162b7c9c20ad15f157c4bafa2797cd6c1a"
ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "build/connected-inputs"
ARTIFACTS = [
    (15434430621, "NomNomUwU-test-jar", "46e78b7b0403788d77b4a718cb86d022511ac8faf1c8035da395ab5c79b4e24e"),
    (15434415833, "NomNomUwU-evidence", "bb13f6e7d86e0392dadc69a7be1293b13ad594d374a476dd5c5c3505ccfabe01"),
]


class SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urllib.parse.urlsplit(newurl).scheme != "https":
            raise RuntimeError("Artifact redirect must remain HTTPS")
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if urllib.parse.urlsplit(newurl).hostname != "api.github.com":
            redirected.remove_header("Authorization")
        return redirected


def request(path, *, binary=False):
    url = f"https://api.github.com/repos/{REPO}/{path}"
    req = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "NomNomUwU-scoped-evidence-reuse",
    })
    with urllib.request.build_opener(SafeRedirect()).open(req, timeout=90) as response:
        data = response.read(25_000_001)
    if len(data) > 25_000_000:
        raise RuntimeError("Unexpectedly large verification input")
    return data if binary else json.loads(data)


def extract(data, directory):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if archive.testzip() is not None:
            raise RuntimeError("Artifact CRC failure")
        names = set()
        for entry in archive.infolist():
            path = PurePosixPath(entry.filename)
            if path.is_absolute() or ".." in path.parts or "\\" in entry.filename or entry.filename in names:
                raise RuntimeError("Unsafe or duplicate artifact entry")
            names.add(entry.filename)
            if entry.is_dir():
                continue
            if entry.file_size > 5_000_000:
                raise RuntimeError("Unexpected artifact entry size")
            target = directory.joinpath(*path.parts)
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(entry))


def main():
    if os.environ.get("GITHUB_REPOSITORY") != REPO or os.environ.get("GITHUB_ACTIONS") != "true":
        raise RuntimeError("This input fetch runs only in the authorized hosted repository")
    run = request(f"actions/runs/{RUN}")
    if run["head_sha"] != COMMIT or run["status"] != "completed" or run["conclusion"] != "success":
        raise RuntimeError("Prior exact beta.3 run is not the expected green run")
    DEST.mkdir(parents=True, exist_ok=True)
    sources = []
    for artifact_id, name, expected in ARTIFACTS:
        metadata = request(f"actions/artifacts/{artifact_id}")
        if metadata["name"] != name or metadata["expired"] or metadata["workflow_run"]["id"] != RUN:
            raise RuntimeError("Prior artifact metadata mismatch or expiry")
        data = request(f"actions/artifacts/{artifact_id}/zip", binary=True)
        if hashlib.sha256(data).hexdigest() != expected:
            raise RuntimeError("Prior artifact archive fingerprint mismatch")
        if name == "NomNomUwU-test-jar":
            extract(data, DEST / "source-test-jar")
            source = DEST / "source-test-jar" / JAR
            if source.stat().st_size != 128750 or hashlib.sha256(source.read_bytes()).hexdigest() != SHA:
                raise RuntimeError("Exact delivered beta.3 JAR mismatch")
            (DEST / JAR).write_bytes(source.read_bytes())
        else:
            extract(data, DEST / "prior-beta3-evidence")
            manifest = json.loads((DEST / "prior-beta3-evidence/manifest.json").read_text())
            if manifest["status"] != "complete" or manifest["source"]["commit"] != COMMIT:
                raise RuntimeError("Prior evidence is incomplete or has wrong source")
            if manifest["source"]["production_jar"]["sha256"] != SHA:
                raise RuntimeError("Prior evidence refers to a different JAR")
        sources.append({"artifact_id": artifact_id, "name": name, "archive_sha256": expected})
    record = {"repository": REPO, "run_id": RUN, "commit": COMMIT,
              "production_jar": {"file": JAR, "bytes": 128750, "sha256": SHA},
              "artifacts": sources, "rebuilt": False,
              "emi": {"installed": False, "reason": "No exact authorized pack dependency identity was supplied or found."}}
    (DEST / "input-provenance.json").write_text(json.dumps(record, indent=2) + "\n")
    print("NOMNOM_CONNECTED_INPUTS_VERIFIED source_run=46535644330 jar_sha256=" + SHA)


if __name__ == "__main__":
    main()
