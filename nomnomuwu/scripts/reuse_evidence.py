#!/usr/bin/env python3
"""Repackage one immutable hosted run; never build, launch Minecraft, or save raw logs."""
import hashlib
import io
import json
import os
from pathlib import Path
import re
import struct
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile

REPO = "WeepingAngeIs/NomNomUwU"
BRANCH = "codex/nomnomuwu-neoforge-1.21.1"
RUN = 46524310401
COMMIT = "0284944fab0e231d264b12323080e8d59e36c3c6"
JOB = 142221125603
MARKER = "[evidence-reuse:46524310401]"
JAR = "NomNomUwU-1.21.1-neoforge-0.1.0-beta.2.jar"
JAR_SHA = "31d7a5c38f841292230288a54bd3ddfbf148e7c77edc96fa5ff597d10cbdbe8e"
JAR_BYTES = 128730
ARTIFACTS = {
    "NomNomUwU-evidence": (15429505246, 174322, "a2704d80d4d375eb16d01acbe1ee50d55a62d8ae6e1a525f1766947e90c99f86"),
    "NomNomUwU-test-jar": (15429665046, 171245, "89f2e4fa02f897015f3a702a9d5b30f645db82196e506e102f59b407ee2303d9"),
}
# Filename, original SHA-256, pixel width/height, byte count, logical width/height, GUI scale.
CAPTURES = [
    ("journal-320x240", "0311f9a43fc2a4aea693799285832368f8e060f57bc7dede5054c80f9335d45c", 640, 480, 20260, 320, 240, 2),
    ("discover-320x240", "1c7f67fc8129b8dfff898dffd26643fa6ad3183828e7c20af3f2809cd7ee6b22", 640, 480, 20611, 320, 240, 2),
    ("cookbook-320x240", "3d3ad0c46716fc59bc282237bcd05c37c0f1a50128f8e7b7ea5378c2c232d836", 640, 480, 19133, 320, 240, 2),
    ("recipe-320x240", "6b3fb11f3629839ee66c2178ef8f38cea454c37832dab552d7667402b362a6ec", 640, 480, 19173, 320, 240, 2),
    ("together-320x240", "843c94717be1e2ae504461fe7a5d67c8c91625a849ca58678580fcc94fa393f5", 640, 480, 20915, 320, 240, 2),
    ("settings-320x240", "0a274884a847936c36f433601e16e959a7b8c421a833ac8f8d2b89ffc83ff77c", 640, 480, 18717, 320, 240, 2),
    ("settings-last-320x240", "83c5e886b8c3efa9e22a06bd4c59d6dcc1c6a09d9098ee039556c6544b37d40f", 640, 480, 18323, 320, 240, 2),
    ("reduced-motion-320x240", "427e03b0f24b4e9ede4e15e1d06b04d2e7eb31c5dc2f4ca5bbb918725e08c007", 640, 480, 20690, 320, 240, 2),
    ("book-spread-480x320", "dcca3d9f190827234410801152e12089a9c590e64bbcacf10d5981d1e454b361", 960, 640, 37964, 480, 320, 2),
    ("page-turn-480x320", "bd2bb63f11669aa6ff6d4cbd2537c80f25b28ae3ca86fd67256bf969b924674b", 960, 640, 39023, 480, 320, 2),
    ("cookbook-search-960x640", "8712a05ae0f2bb0ce9564d658be5a800183f16da39f27e120642bf2587448952", 960, 640, 36600, 960, 640, 1),
]
META_FILES = {"index.md", "manifest.json", "results/client-smoke.json", "results/headless-results.json", "results/provenance.json", "results/selected-results.txt"}
COLLECTOR_STEP = "Collect scoped screenshot and test evidence"
SUCCESS_STEPS = {
    "Compile production and separate test mod", "Disposable hosted GameTest world",
    "Render journal and settings in disposable hosted client", "Audit production JAR and capture provenance",
    "Upload test JAR", "Upload reviewable evidence",
}
EXPLANATION = (
    "The source run's compile, 17 headless GameTests, 11-capture client smoke and JAR audit succeeded. "
    "Its overall result was failure solely because the evidence reporter did not parse the 722.3 ms duration. "
    "This evidence-only run repairs that report from the original job's allowlisted numeric summaries. "
    "It performs no build, game test, Minecraft launch or new screenshot capture."
)


class EvidenceError(Exception):
    pass


def require(condition, message):
    if not condition:
        raise EvidenceError(message)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def github_get(path, token):
    """GET only. Inspect redirects ourselves; never forward credentials off api.github.com."""
    url = f"https://api.github.com/repos/{REPO}/{path}"
    opener = urllib.request.build_opener(NoRedirect())
    authenticated = True
    for _ in range(5):
        parsed = urllib.parse.urlsplit(url)
        host = parsed.hostname or ""
        require(parsed.scheme == "https" and parsed.port in (None, 443)
                and not parsed.username and not parsed.password
                and (host == "api.github.com" or host.endswith(".blob.core.windows.net")
                     or host.endswith(".githubusercontent.com")), "Unexpected download redirect host.")
        headers = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "NomNomUwU-evidence-reuse"}
        if authenticated and host == "api.github.com":
            headers["Authorization"] = f"Bearer {token}"
        try:
            with opener.open(urllib.request.Request(url, headers=headers, method="GET"), timeout=60) as response:
                data = response.read(16 * 1024 * 1024 + 1)
                require(len(data) <= 16 * 1024 * 1024, "Source response exceeds the evidence size limit.")
                return data
        except urllib.error.HTTPError as exc:
            if exc.code in (301, 302, 303, 307, 308) and exc.headers.get("Location"):
                destination = urllib.parse.urljoin(url, exc.headers["Location"])
                authenticated = authenticated and urllib.parse.urlsplit(destination).hostname == "api.github.com"
                url = destination
                exc.close()
                continue
            code = exc.code
            exc.close()
            raise EvidenceError(f"Read-only GitHub request failed (HTTP {code}).") from None
        except (urllib.error.URLError, TimeoutError):
            raise EvidenceError("Read-only GitHub download failed; no raw response was saved.") from None
    raise EvidenceError("Too many source-download redirects.")


def verify_source(run, jobs, artifacts):
    require(run["id"] == RUN and run["head_sha"] == COMMIT and run["head_branch"] == BRANCH
            and run["repository"]["full_name"] == REPO
            and run["path"] == ".github/workflows/nomnomuwu.yml" and run["run_attempt"] == 1
            and run["status"] == "completed" and run["conclusion"] == "failure", "Source run identity or state mismatch.")
    require(jobs["total_count"] == 1 and len(jobs["jobs"]) == 1, "Unexpected source jobs.")
    job = jobs["jobs"][0]
    require(job["id"] == JOB and job["run_id"] == RUN and job["head_sha"] == COMMIT
            and job["name"] == "build-and-test" and job["status"] == "completed" and job["conclusion"] == "failure", "Source job identity or state mismatch.")
    steps = {step["name"]: step["conclusion"] for step in job["steps"]}
    require(len(steps) == len(job["steps"]) and all(step["status"] == "completed" for step in job["steps"]), "Source steps incomplete or duplicated.")
    require(all(steps.get(name) == "success" for name in SUCCESS_STEPS)
            and {name for name, outcome in steps.items() if outcome != "success"} == {COLLECTOR_STEP}
            and steps[COLLECTOR_STEP] == "failure", "Source failure was not confined to evidence collection.")
    require(artifacts["total_count"] == 2 and len(artifacts["artifacts"]) == 2, "Unexpected source artifacts.")
    for name, (artifact_id, size, sha) in ARTIFACTS.items():
        found = [a for a in artifacts["artifacts"] if a["id"] == artifact_id]
        require(len(found) == 1, "Pinned source artifact missing.")
        artifact = found[0]
        require(artifact["name"] == name and artifact["size_in_bytes"] == size
                and artifact["digest"] == f"sha256:{sha}" and artifact["expired"] is False
                and artifact["workflow_run"]["id"] == RUN and artifact["workflow_run"]["head_sha"] == COMMIT,
                "Source artifact metadata mismatch.")
    return {name: steps[name] for name in sorted(SUCCESS_STEPS | {COLLECTOR_STEP})}


def unpack(data, name, allowed):
    _, size, sha = ARTIFACTS[name]
    require(len(data) == size and hashlib.sha256(data).hexdigest() == sha, "Pinned artifact ZIP bytes or digest mismatch.")
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        names = archive.namelist()
        require(set(names) == allowed and len(names) == len(allowed), "Unexpected or duplicate artifact files.")
        require(sum(info.file_size for info in archive.infolist()) < 4 * 1024 * 1024, "Uncompressed artifact exceeds limit.")
        return {name: archive.read(name) for name in names}


def encoded(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


def repackage(evidence_zip, jar_zip, log, collection_run, collection_commit, verified_steps):
    filenames = {f"screenshots/nomnomuwu-{pin[0]}.png" for pin in CAPTURES}
    files = unpack(evidence_zip, "NomNomUwU-evidence", META_FILES | filenames)
    jars = unpack(jar_zip, "NomNomUwU-test-jar", {JAR, JAR.replace(".jar", "-sources.jar"), "provenance.json"})
    require(len(jars[JAR]) == JAR_BYTES and hashlib.sha256(jars[JAR]).hexdigest() == JAR_SHA, "Production JAR fingerprint mismatch.")
    provenance = json.loads(jars["provenance.json"])
    require(provenance["file"] == JAR and provenance["sha256"] == JAR_SHA and provenance["bytes"] == JAR_BYTES
            and provenance["commit"] == COMMIT and provenance["run_id"] == str(RUN)
            and provenance["minecraft"] == "1.21.1" and provenance["neoforge"] == "21.1.255"
            and provenance["java"] == 21, "Production provenance mismatch.")
    manifest = json.loads(files["manifest.json"])
    source = manifest["source"]
    require(json.loads(files["results/provenance.json"]) == source
            and source["repository"] == REPO and source["commit"] == COMMIT and source["run_id"] == str(RUN)
            and source["production_jar"]["file"] == JAR and source["production_jar"]["sha256"] == JAR_SHA
            and source["production_jar"]["bytes"] == JAR_BYTES and source["production_jar"]["matches_source_provenance"] is True,
            "Evidence source binding mismatch.")
    scenarios = manifest["visual_scenarios"]
    require(len(scenarios) == 11 and {s["file"] for s in scenarios} == filenames, "Source capture set mismatch.")
    for stem, sha, width, height, size, gui_width, gui_height, scale in CAPTURES:
        filename = f"screenshots/nomnomuwu-{stem}.png"
        data = files[filename]
        require(len(data) == size and hashlib.sha256(data).hexdigest() == sha
                and data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR"
                and struct.unpack(">II", data[16:24]) == (width, height), "Original PNG fingerprint or dimensions mismatch.")
        scenario = next(s for s in scenarios if s["file"] == filename)
        require(scenario["source"] == source and scenario["sha256"] == sha and scenario["bytes"] == size
                and (scenario["imageWidth"], scenario["imageHeight"]) == (width, height)
                and (scenario["framebufferWidth"], scenario["framebufferHeight"]) == (width, height)
                and (scenario["guiWidth"], scenario["guiHeight"], scenario["guiScale"]) == (gui_width, gui_height, scale)
                and scenario["worldOpened"] is False and scenario["syntheticSnapshot"] is True
                and scenario["status"] == "captured", "Capture scope or provenance mismatch.")
    client = manifest["client_smoke"]
    require(json.loads(files["results/client-smoke.json"]) == client and client["passed"] is True
            and client["worldOpened"] is False and client["status"] == "passed" and client["captured_count"] == 11
            and all(value is True for value in client["checks"].values()), "Original client check results mismatch.")
    headless = manifest["headless"]
    require(json.loads(files["results/headless-results.json"]) == headless
            and headless["workflow_step_outcome"] == "success" and headless["expected_required_tests"] == 17
            and headless["passed_required_tests"] == 17 and headless["completed_tests"] is None
            and headless["duration_seconds"] is None and headless["status"] == "not_verified" and headless["screenshots"] == [],
            "Source headless report does not match the known duration-parser defect.")
    require(manifest["status"] == "incomplete"
            and manifest["issues"] == ["Successful completion of all 17 headless tests was not established."], "Unexpected source evidence defect.")
    # Raw logs exist only in memory; only these exact numeric messages can affect the output.
    completions = re.findall(r"\b(\d+) GAME TESTS COMPLETE IN\s*([0-9]+(?:\.[0-9]+)?)\s*(ms|s)\b", log)
    passed = re.findall(r"\bAll (\d+) required tests passed :\)", log)
    require(set(completions) == {("17", "722.3", "ms")} and set(passed) == {"17"}
            and not re.search(r"\b[1-9]\d* required tests failed\b", log), "Exact successful source GameTest summaries were not established.")
    headless.update(completed_tests=17, duration_reported="722.3", duration_unit="ms", duration_seconds=0.7223, status="passed")
    collection = {
        "mode": "evidence-only-reuse", "builds_or_tests_performed_by_collector": False,
        "description": EXPLANATION, "repository": REPO, "run_id": collection_run,
        "run_url": f"https://github.com/{REPO}/actions/runs/{collection_run}", "commit": collection_commit,
        "source_run_id": str(RUN), "source_commit": COMMIT, "source_job_id": str(JOB),
        "source_overall_conclusion": "failure", "source_failure_scope": "evidence reporter only",
        "verified_source_steps": verified_steps,
        "source_artifacts": [{"name": name, "id": aid, "zip_bytes": size, "zip_sha256": sha}
                             for name, (aid, size, sha) in ARTIFACTS.items()],
    }
    manifest.update(status="complete", issues=[], collection=collection)
    files["manifest.json"] = encoded(manifest)
    files["results/headless-results.json"] = encoded(headless)
    files["results/collection-provenance.json"] = encoded(collection)
    files["results/selected-results.txt"] = (
        "Headless GameTests: passed (source run 46524310401; no screenshots).\n"
        "17 GAME TESTS COMPLETE IN 722.3 ms\nAll 17 required tests passed :)\n"
        "Client fixture smoke: passed; 11/11 planned captures (10 required).\n"
        "Evidence-only reuse: no builds, game tests, Minecraft launches or new captures.\n"
    ).encode("utf-8")
    index = files["index.md"].decode("utf-8")
    replacements = {
        "**Collection:** same-workflow-run-collection. **Evidence status:** incomplete.": "**Collection:** evidence-only-reuse. **Evidence status:** complete.",
        "Collected after this workflow's existing build and checks; the collector performs no tests.":
            EXPLANATION + f"\n\nCollection run: {collection['run_url']}\n\nCollection commit: `{collection_commit}`. "
            "All screenshot and JAR bindings below remain tied to the original source run. "
            "[Collection provenance and verified source ZIP digests](results/collection-provenance.json).",
        "Status: **not_verified**. Required tests reported passed: **17** of **17**.":
            "Status: **passed**. Required tests reported passed: **17** of **17**. Source duration: **722.3 ms** (**0.7223 s**).",
        "- Successful completion of all 17 headless tests was not established.":
            "None. The original duration-parser reporting defect is corrected from the source job's allowlisted summaries; no game checks were rerun.",
    }
    for old, new in replacements.items():
        require(index.count(old) == 1, "Source review index does not match the expected report.")
        index = index.replace(old, new)
    files["index.md"] = index.encode("utf-8")
    return files


def main():
    require(os.environ.get("GITHUB_REPOSITORY") == REPO and os.environ.get("GITHUB_EVENT_NAME") == "push"
            and os.environ.get("GITHUB_REF") == f"refs/heads/{BRANCH}", "Evidence reuse requires this repository's gated branch push workflow.")
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    require(MARKER in event["head_commit"]["message"], "Evidence-only commit marker missing.")
    collection_run, collection_commit = os.environ["GITHUB_RUN_ID"], os.environ["GITHUB_SHA"]
    require(collection_run.isdigit() and collection_run != str(RUN)
            and re.fullmatch(r"[0-9a-f]{40}", collection_commit), "Invalid evidence-only collection identity.")
    token = os.environ.get("GITHUB_TOKEN")
    require(bool(token), "Read-only Actions token missing.")
    run = json.loads(github_get(f"actions/runs/{RUN}", token))
    jobs = json.loads(github_get(f"actions/runs/{RUN}/jobs?filter=all&per_page=100", token))
    artifacts = json.loads(github_get(f"actions/runs/{RUN}/artifacts?per_page=100", token))
    verified_steps = verify_source(run, jobs, artifacts)
    archives = {name: github_get(f"actions/artifacts/{pin[0]}/zip", token) for name, pin in ARTIFACTS.items()}
    log = github_get(f"actions/jobs/{JOB}/logs", token).decode("utf-8")
    files = repackage(archives["NomNomUwU-evidence"], archives["NomNomUwU-test-jar"], log,
                      collection_run, collection_commit, verified_steps)
    del log  # Never persist or print raw logs, authentication headers or signed download URLs.
    output = Path(__file__).resolve().parents[1] / "build/evidence"
    require(not output.exists() or not any(output.iterdir()), "Evidence output must be empty.")
    for name, data in files.items():
        target = output / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    print("Verified immutable source artifacts; packaged 11 original PNGs and corrected results. No build or game was run.")


if __name__ == "__main__":
    try:
        main()
    except EvidenceError as exc:
        print(f"Evidence reuse refused: {exc}", file=sys.stderr)
        sys.exit(1)
    except Exception:
        # Do not emit tracebacks: network exceptions can contain signed URLs or raw responses.
        print("Evidence reuse refused: malformed source evidence or an unavailable read-only download.", file=sys.stderr)
        sys.exit(1)
