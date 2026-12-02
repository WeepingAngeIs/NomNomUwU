#!/usr/bin/env python3
"""Bind original two-client captures to exact archives; preserve prior green evidence."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tomllib
import zipfile

from verify_connected_pixels import verify as verify_pixels

ROOT = Path(__file__).resolve().parents[1]
INPUT = ROOT / "build/connected-inputs"
SHARED = ROOT / "run-connected/shared"
OUT = ROOT / "build/connected-evidence"
REPO = "WeepingAngeIs/NomNomUwU"
PRIOR_COMMIT = "254337662d40bb0574cfc083893ff494a79ab49e"
PRIOR_RUN = "46809339604"
PRIOR_SHA = "57d5e88ed0076ed64ecde48ad905c8162b7c9c20ad15f157c4bafa2797cd6c1a"
VERSION = "0.1.0-beta.4"
JAR = "NomNomUwU-1.21.1-neoforge-" + VERSION + ".jar"
EXPECTED = [
    "nearby-hunger-visible", "stranger-feeding-duplicate-input", "split-one-bread-two-first-tastes",
    "repeated-split-no-duplicate-discovery", "modded-odd-meal-first-heart", "connected-journal-first-heart",
    "close-recipient-book", "both-players-earn-own-milestone", "repeat-meal-keeps-one-heart-each",
    "recipient-book-opt-out", "immediate-opt-out-rejects-feeding", "opt-out-also-rejects-sharing",
    "recipient-book-re-enables-meals", "close-recipient-settings-book", "connected-journal-both-tastes",
    "connected-cookbook-reveals-tasted-bread", "connected-recipe-keyboard-entry", "close-connected-recipe",
    "nearby-hunger-after-interactions", "targeted-hunger-hidden-when-looking-away",
    "together-wrapped-spread-first", "together-wrapped-spread-last",
    "together-wrapped-compact-first", "together-wrapped-compact-last",
    "compact-book-opt-out", "compact-opt-out-rejects-feeding", "compact-book-re-enables-meals",
    "together-reduced-motion-pagination", "close-compact-book", "hunger-half-cell-day-a",
    "hunger-seven-day-a", "hunger-full-day-a", "hunger-five-night-a", "hunger-five-night-b",
    "hunger-hide-through-book", "hunger-local-hidden-b", "hunger-show-through-book", "hunger-visible-after-restore-b",
]
COMMON_CLASSES = {"dev.anya.nomnomuwu." + name for name in
                  ("NomNomUwU", "FoodInteractions", "NomNetwork", "NomData", "NomProgress", "FoodCatalog")}
CLIENT_CLASSES = {"dev.anya.nomnomuwu.client." + name for name in
                  ("NomClient", "NomJournalScreen", "NomRecipeScreen", "NomSettingsScreen", "BookUi", "BookButton")}
PROBE_CLASS = "dev.anya.nomnomuwu.connected.ConnectedRuntimeProof"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(path):
    return json.loads(path.read_text()) if path.is_file() else None


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + "\n")


def safe_copy_json(source, relative):
    value = read(source)
    if value is None:
        return None
    serialized = json.dumps(value)
    # These files originate in a controlled fixture and contain only allowlisted roles,
    # counters, archive metadata and scenario assertions. Never publish raw game logs.
    if any(secret in serialized for secret in ("Bearer ", "ghp_", "github_pat_", "/home/runner/", "/workspace/")):
        raise ValueError("Unsafe runtime result content")
    write(OUT / relative, value)
    return value


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    issues = []
    run_id = os.environ.get("GITHUB_RUN_ID", "unknown")
    commit = os.environ.get("GITHUB_SHA", "unknown")
    run_url = f"https://github.com/{REPO}/actions/runs/{run_id}"
    inputs = safe_copy_json(INPUT / "input-provenance.json", "results/input-provenance.json")
    expected = inputs.get("production_jar", {}) if inputs else {}
    SHA, size = expected.get("sha256"), expected.get("bytes", 0)
    SOURCE_COMMIT, SOURCE_RUN = commit, run_id
    if (not inputs or inputs.get("repository") != REPO or inputs.get("commit") != commit
            or inputs.get("run_id") != run_id or inputs.get("rebuilt") is not True
            or expected.get("file") != JAR or expected.get("version") != VERSION
            or inputs.get("unchanged_gameplay", {}).get("only_authorized_client_entries_changed") is not True):
        issues.append("Candidate fingerprint or narrow-change audit is missing or mismatched.")
    production = {"file": JAR, "sha256": SHA, "bytes": size,
                  "source_commit": SOURCE_COMMIT, "source_run_id": SOURCE_RUN, "rebuilt": True}
    result = {"schema_version": 4, "artifact": "NomNomUwU-evidence", "status": "incomplete",
              "repository": REPO, "harness_commit": commit, "run_id": run_id, "run_url": run_url,
              "production_jar": production, "issues": issues, "screenshots": [],
              "scope": "One disposable dedicated server with two separate graphical Minecraft clients over loopback TCP.",
              "entry_points": "Normal use-key/sneak interactions and J / Tab / Enter journal controls; no production handler calls or synthetic snapshots.",
              "gaps": ["Installed EMI: exact approved dependency identity unavailable; no EMI JAR added.",
                       "Full Unyielding pack integration and Internet latency were not exercised.",
                       "Original images support visual inspection; headless tests retain their original separate scope."],
              "workflow_outcomes": {key: os.environ.get("NOM_" + key.upper() + "_OUTCOME", "unknown")
                                    for key in ("inputs", "fixtures", "fingerprint", "connected", "jar_audit")}}
    if any(value != "success" for value in result["workflow_outcomes"].values()):
        issues.append("One or more required workflow steps did not succeed.")
    result["unchanged_gameplay"] = inputs.get("unchanged_gameplay") if inputs else None
    prior = INPUT / "prior-beta3-connected"
    prior_manifest = read(prior / "manifest.json")
    if (prior_manifest and prior_manifest.get("status") == "complete"
            and prior_manifest.get("harness_commit") == PRIOR_COMMIT
            and prior_manifest.get("run_id") == PRIOR_RUN
            and prior_manifest["production_jar"]["sha256"] == PRIOR_SHA):
        shutil.copytree(prior, OUT / "prior-beta3-connected", dirs_exist_ok=True)
        result["reused_prior_evidence"] = {
            "run_id": PRIOR_RUN, "commit": PRIOR_COMMIT,
            "run_url": f"https://github.com/{REPO}/actions/runs/{PRIOR_RUN}",
            "manifest": "prior-beta3-connected/manifest.json", "headless_tests": 17,
            "synthetic_visual_captures": 11, "prior_connected_steps": 20, "prior_connected_captures": 13,
            "rerun": False, "known_visual_findings": ["Inconsistent hunger-fill contrast", "Together text clipping"],
            "scope": "Prior beta.3 evidence remains historical. Its nested 17 headless tests have no screenshots; 11 earlier UI captures used synthetic snapshots without a world."
        }
    else:
        issues.append("Prior green beta.3 connected evidence was unavailable or mismatched.")
    jar = ROOT / "build/libs" / JAR
    fixture_files = list((ROOT / "build/connected-fixtures").glob("*.jar"))
    fixture = fixture_files[0] if len(fixture_files) == 1 else None
    archive_valid = jar.is_file() and jar.stat().st_size == size and digest(jar) == SHA
    if archive_valid:
        with zipfile.ZipFile(jar) as archive:
            metadata = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
            dependencies = {entry["modId"]: entry["versionRange"] for entry in metadata["dependencies"]["nomnomuwu"]}
            ranges = {"minecraft": dependencies.get("minecraft"), "neoforge": dependencies.get("neoforge"),
                      "java": metadata["features"]["nomnomuwu"]["javaVersion"], "loader": metadata["loaderVersion"]}
            archive_valid = (ranges == {"minecraft": "[1.21.1]", "neoforge": "[21.1.249]", "java": "[21,22)", "loader": "[4,)"}
                             and metadata["mods"][0]["version"] == VERSION and metadata["mods"][0]["modId"] == "nomnomuwu")
            production["dependency_ranges"] = ranges
    if not archive_valid:
        issues.append("Exact production archive identity or metadata failed verification.")
    fixture_identity = {"file": fixture.name, "bytes": fixture.stat().st_size, "sha256": digest(fixture)} if fixture else None
    result["fixture_jar"] = fixture_identity
    if not fixture_identity:
        issues.append("Separate connected fixture archive missing or ambiguous.")

    proofs = {}
    runtime_valid = archive_valid and fixture_identity is not None
    for role in ("server", "a", "b"):
        proof = safe_copy_json(SHARED / f"runtime-{role}.json", f"results/runtime-{role}.json")
        proofs[role] = proof
        valid = bool(proof and proof.get("status") == "runtime-identity-verified" and proof.get("complete") is True
                     and proof.get("role") == role and "complete" in proof.get("checkpoints", [])
                     and proof.get("minecraft") == "1.21.1" and proof.get("neoforge") == "21.1.249"
                     and proof.get("java", {}).get("feature") == 21
                     and proof.get("java", {}).get("runtime_version") == "21.0.13.1+2-LTS"
                     and proof.get("production_jar") == {"file": JAR, "bytes": size, "sha256": SHA}
                     and proof.get("fixture_jar") == fixture_identity
                     and proof.get("production_source", {}).get("commit") == SOURCE_COMMIT
                     and proof.get("production_source", {}).get("run_id") == SOURCE_RUN
                     and proof.get("production_source", {}).get("reused_without_rebuild") is False
                     and proof.get("harness_source", {}).get("commit") == commit
                     and proof.get("harness_source", {}).get("run_id") == run_id
                     and proof.get("launch_distribution") == ("DEDICATED_SERVER" if role == "server" else "CLIENT")
                     and proof.get("origin", {}).get("kind") == "packaged-jar"
                     and proof.get("origin", {}).get("mod_file_matches_expected") is True
                     and proof.get("mod") == {"id": "nomnomuwu", "version": VERSION,
                                              "minecraft_range": "[1.21.1]", "neoforge_range": "[21.1.249]",
                                              "java_range": "[21,22)", "loader_range": "[4,)"}
                     and proof.get("installed_emi") is False)
        if valid:
            origins = proof.get("origin", {}).get("code_sources", [])
            expected_classes = COMMON_CLASSES | {PROBE_CLASS} | (CLIENT_CLASSES if role != "server" else set())
            valid = len(origins) == len(expected_classes) and {entry.get("class") for entry in origins} == expected_classes and all(
                entry.get("matches_expected") is True and entry.get("resource_bytes_match_archive") is True
                and entry.get("class_major_version") == 65
                and entry.get("archive") == (fixture_identity["file"] if entry.get("class") == PROBE_CLASS else JAR)
                for entry in origins)
            checkpoints = set(proof.get("checkpoints", []))
            required_checkpoints = {"dedicated-server-started", "two-real-clients-connected"} | {"scenario:" + name for name in EXPECTED} if role == "server" else {"client-ready"}
            valid = valid and required_checkpoints <= checkpoints
        if not valid:
            runtime_valid = False
            issues.append(f"Incomplete or mismatched runtime archive proof for {role}.")
    result["runtime_verified"] = runtime_valid
    result["runtime_proofs"] = {role: f"results/runtime-{role}.json" for role in proofs if proofs[role]}
    supervisor = safe_copy_json(SHARED / "supervisor-result.json", "results/supervisor-result.json")
    safe_copy_json(SHARED / "selected-diagnostics.json", "results/selected-diagnostics.json")
    server = safe_copy_json(SHARED / "server-result.json", "results/server-result.json")
    clients = {role: safe_copy_json(SHARED / f"client-{role}-result.json", f"results/client-{role}-result.json") for role in ("a", "b")}
    for role in ("a", "b"):
        safe_copy_json(SHARED / f"failure-{role}.json", f"results/failure-{role}.json")
    scenarios = server.get("scenarios", []) if server else []
    if (not supervisor or supervisor.get("status") != "passed" or supervisor.get("production_bytes_unchanged_after_run") is not True
            or supervisor.get("tested_jar_sha256") != SHA or supervisor.get("production_rebuilt") is not True):
        issues.append("Connected process supervisor did not pass.")
    if not server or server.get("status") != "passed" or server.get("transport") != "real-tcp-loopback" or server.get("clients") != 2:
        issues.append("Two real connected clients did not complete the authoritative server scenarios.")
    if [value.get("scenario") for value in scenarios] != EXPECTED or not all(value.get("status") == "passed" for value in scenarios):
        issues.append("Required connected scenario set is incomplete.")
    for role, client in clients.items():
        if not client or client.get("status") != "passed" or client.get("passed") is not True or client.get("syntheticSnapshot") is not False:
            issues.append(f"Connected client {role} did not pass its actual input checks.")
        elif not all(client.get("checks", {}).get(key) is True for key in ("realDedicatedConnection", "twoPlayersVisible")):
            issues.append(f"Connected client {role} lacks the actual connection assertions.")
    required_client_checks = {"a": ("togetherSpreadWrapped", "togetherKeyboardPagination", "togetherRowHover"),
                              "b": ("togetherCompactWrapped", "togetherKeyboardPagination", "togetherReducedMotion", "localHungerControlThroughBook", "togetherRowHover")}
    for role, checks in required_client_checks.items():
        if not clients[role] or not all(clients[role].get("checks", {}).get(key) is True for key in checks):
            issues.append("Missing connected visual-control checks for " + role)
    for scenario in scenarios:
        client = clients.get(scenario.get("client_role"))
        acks = client.get("commands", []) if client else []
        matches = [ack for ack in acks if ack.get("id") == scenario.get("command_id")]
        if len(matches) != 1 or matches[0].get("ok") is not True or matches[0].get("action") != scenario.get("action"):
            issues.append("Missing or mismatched real client acknowledgement: " + scenario.get("scenario", "unknown"))
    result["connected_results"] = {"passed_scenarios": sum(s.get("status") == "passed" for s in scenarios),
                                   "required_scenarios": len(EXPECTED), "results": "results/server-result.json"}
    captures = {(role, entry["filename"]): entry for role, client in clients.items() if client
                for entry in client.get("captureDetails", [])}
    expected_captures = [scenario for scenario in scenarios if scenario.get("screenshot")]
    for scenario in expected_captures:
        role, filename = scenario["client_role"], scenario["screenshot"]
        detail = captures.get((role, filename))
        source = ROOT / "run-connected" / role / "screenshots" / filename
        if not detail or not source.is_file() or source.read_bytes()[:8] != b"\x89PNG\r\n\x1a\n":
            issues.append("Missing original connected capture: " + filename)
            continue
        if detail.get("syntheticSnapshot") is not False or detail.get("networkConnected") is not True:
            issues.append("Connected capture has wrong scope: " + filename)
            continue
        image_bytes = source.read_bytes()
        width, height = struct.unpack(">II", image_bytes[16:24])
        if (width, height) != (detail.get("framebufferWidth"), detail.get("framebufferHeight")):
            issues.append("Capture dimensions differ from the actual framebuffer: " + filename)
        relative = "screenshots/connected/" + filename
        destination = OUT / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(image_bytes)
        capture_proof = proofs.get(role)
        checkpoint = "capture:" + filename.removesuffix(".png")
        bound = bool(runtime_valid and capture_proof and checkpoint in capture_proof.get("checkpoints", []))
        if not bound:
            issues.append("Capture lacks a matching completed runtime proof: " + filename)
        if detail.get("commandId") != scenario.get("command_id"):
            issues.append("Capture command does not match its authoritative scenario: " + filename)
        result["screenshots"].append({"scenario": scenario["scenario"], "client_role": role,
            "file": relative, "sha256": hashlib.sha256(image_bytes).hexdigest(), "bytes": len(image_bytes),
            "width": width, "height": height, "original_unmodified": True,
            "run_id": run_id, "harness_commit": commit, "production_commit": SOURCE_COMMIT,
            "tested_jar_sha256": SHA if bound else None, "runtime_bound": bound,
            "scope": "actual connected disposable Minecraft client; normal server-backed state",
            "capture_details": detail})
    if len(result["screenshots"]) != 27:
        issues.append("Required original connected screenshot set is incomplete (expected 27).")
    try:
        pixel_results = verify_pixels(OUT, scenarios, clients)
        result["hunger_pixel_verification"] = {"status": pixel_results["status"], "results": "results/hunger-pixel-results.json",
                                               "required_captures": pixel_results["required_captures"]}
        if pixel_results["status"] != "passed":
            issues.append("Original-framebuffer hunger fill or contrast verification did not pass.")
    except (ValueError, KeyError, TypeError, OSError, StopIteration):
        issues.append("Original-framebuffer hunger pixel verification was incomplete.")
    if runtime_valid and not issues:
        result["status"] = "complete"
        result["execution_binding"] = "The exact beta.4 visual-fix JAR was loaded and fingerprinted in one dedicated server and both connected clients; all scenarios and capture checkpoints completed."
    else:
        result["execution_binding"] = None
    write(OUT / "manifest.json", result)
    selected = [f"Connected verification: {result['status']}", f"Run: {run_url}", f"Harness commit: {commit}",
                f"Production source: {SOURCE_COMMIT}", f"Production JAR SHA-256: {SHA}",
                "Previous beta.3 evidence preserved; headless and synthetic UI jobs were not rerun."]
    selected.extend(f"PASS {s['scenario']} network_interactions={s.get('real_network_interactions', 0)}" for s in scenarios if s.get("status") == "passed")
    selected.extend("GAP " + issue for issue in result["gaps"])
    selected.extend("INCOMPLETE " + issue for issue in issues)
    (OUT / "results").mkdir(exist_ok=True)
    (OUT / "results/selected-results.txt").write_text("\n".join(selected) + "\n")
    lines = ["# NomNomUwU connected-client evidence", "", f"Status: **{result['status']}**", "",
             f"[Hosted run]({run_url}) — harness commit `{commit}`.", "",
             f"Exact candidate JAR: `{JAR}` — {size:,} bytes — SHA-256 `{SHA}`.", "",
             f"Production source `{SOURCE_COMMIT}` built and checked in [this run](https://github.com/{REPO}/actions/runs/{SOURCE_RUN}).",
             "", "## New connected scope", "", result["scope"], "", result["entry_points"], "",
             "No account credentials, live world, private pack inputs or existing server are used. The fixture item uses an authorized vanilla model reference; no third-party artwork is included.",
             "", "## Original new screenshots", "", "| Scenario | Original capture |", "|---|---|"]
    lines.extend(f"| {capture['scenario']} | [{Path(capture['file']).name}]({capture['file']}) |" for capture in result["screenshots"])
    lines += ["", "## Reused green evidence", "",
              "[Original beta.3 connected evidence](prior-beta3-connected/index.md) retains its own run, JAR and known visual defects. Its nested 17 headless tests have no screenshots; 11 earlier UI captures use synthetic snapshots without a world. Historical evidence is not relabeled as a new beta.4 test.",
              "", "## Results and limits", "", "See [machine-readable manifest](manifest.json) and [selected results](results/selected-results.txt).", ""]
    lines.extend("- " + gap for gap in result["gaps"] + issues)
    (OUT / "index.md").write_text("\n".join(lines) + "\n")
    print(f"NOMNOM_CONNECTED_EVIDENCE status={result['status']} scenarios={len(scenarios)} captures={len(result['screenshots'])}")
    for issue in issues:
        print("NOMNOM_CONNECTED_EVIDENCE_GAP " + issue)
    if issues:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
