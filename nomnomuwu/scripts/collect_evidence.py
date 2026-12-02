#!/usr/bin/env python3
"""Package existing allowlisted evidence; never build, launch Minecraft, or rerun tests."""

import argparse
from decimal import Decimal
import hashlib
import json
import math
import os
from pathlib import Path
import re
import struct
import tomllib
import zipfile


REPOSITORY = "WeepingAngeIs/NomNomUwU"
EXPECTED_TESTS = 17
EXPECTED_VERSION = "0.1.0-beta.4"
EXPECTED_JAR = f"NomNomUwU-1.21.1-neoforge-{EXPECTED_VERSION}.jar"
EXPECTED_RUNTIME = dict(minecraft="1.21.1", neoforge="21.1.249", java_feature=21,
                        java_runtime_version="21.0.13.1+2-LTS")
EXPECTED_RANGES = dict(minecraft="[1.21.1]", neoforge="[21.1.249]", loader="[4,)", java="[21,22)")
COMMON_ORIGIN_CLASSES = {
    "dev.anya.nomnomuwu.NomNomUwU", "dev.anya.nomnomuwu.FoodInteractions", "dev.anya.nomnomuwu.NomNetwork",
}
CLIENT_ORIGIN_CLASSES = {
    "dev.anya.nomnomuwu.client.NomJournalScreen", "dev.anya.nomnomuwu.client.NomRecipeScreen",
    "dev.anya.nomnomuwu.client.NomSettingsScreen", "dev.anya.nomnomuwu.client.BookUi", "dev.anya.nomnomuwu.client.BookButton",
}
FIXTURE_ORIGIN_CLASS = "dev.anya.nomnomuwu.gametest.NomTestMod"
SERVER_CHECKPOINTS = {"gametest-registration"} | {"gametest:" + name for name in (
    "strangersFeedVanillaThroughInteraction", "recipientOptOutIsImmediateAndPersistent",
    "deliberateShareConsumesOneAndCreditsBoth", "oddModdedMealKeepsExactHalvesAcrossPersistence",
    "duplicateAndOffhandCallsCannotDoubleConsume", "moddedContainerReturnsExactlyOnceToGiver",
    "sharedContainerMealReturnsOneContainer", "harmfulAndCustomFoodsFailBeforeConsumption",
    "beneficialEffectUsesNativeConsumptionOnlyOnce", "changingEffectSupplierCannotReplaceValidatedEffect",
    "eligibilityRejectsRangeFullnessAndNonfoodBeforeConsume", "invalidFoodComponentsFailWithoutConsumption",
    "progressHeartsAndOptOutSurvivePlayerReplacement", "percentageCommandsAreExplicitAndPermissionChecked",
    "serverSettingsRejectInvalidPatchAtomically", "cookbookRevealsRecipesOnlyAfterRecipientsTaste",
    "clientActionsCannotGrantAuthorityAndOptOutIsImmediate",
)}
LEGACY_CAPTURES = (
    ("journal", "nomnomuwu-journal-320x240.png", "Journal, progress, navigation and receiving toggles; opt-out is fixture state."),
    ("cookbook", "nomnomuwu-cookbook-320x240.png", "Cookbook with one revealed bread recipe and a fixture hidden-recipe count."),
    ("revealed-recipe", "nomnomuwu-recipe-320x240.png", "Revealed bread ingredients; EMI link disabled because EMI is absent."),
    ("settings-first", "nomnomuwu-settings-320x240.png", "First settings page and milestone controls; operator access is fixture state."),
    ("settings-last", "nomnomuwu-settings-last-320x240.png", "Last settings page with hunger range/visibility; no in-world hunger bar is shown."),
)
CAPTURES = (
    ("journal", "nomnomuwu-journal-320x240.png", "Compact illustrated journal and Tried foods; progress is fixture data."),
    ("discover", "nomnomuwu-discover-320x240.png", "Compact Discover tab with categorized hints and hidden food identities."),
    ("cookbook-focus", "nomnomuwu-cookbook-320x240.png", "Cookbook Bread row focused through Tab; visible focus is captured before Enter."),
    ("recipe", "nomnomuwu-recipe-320x240.png", "Revealed Bread recipe opened by Enter; EMI is absent."),
    ("together", "nomnomuwu-together-320x240.png", "Together feeding/sharing controls; receiving status is a synthetic fixture, not a live interaction."),
    ("settings-first", "nomnomuwu-settings-320x240.png", "First operator-settings page, accessed with fixture authority."),
    ("settings-last", "nomnomuwu-settings-last-320x240.png", "Last settings page after keyboard navigation and layout checks on every page."),
    ("reduced-motion", "nomnomuwu-reduced-motion-320x240.png", "Reduced motion enabled; actual preference save/reload and skipped animation are separately asserted."),
    ("wide-spread", "nomnomuwu-book-spread-480x320.png", "Wide two-page book after resizing the real hosted client window."),
    ("page-turn", "nomnomuwu-page-turn-480x320.png", "Optional real mid-turn frame, captured only if observed during rendering; no fabricated animation time."),
    ("wide-search", "nomnomuwu-cookbook-search-960x640.png", "Cookbook search typed after GUI-scale change; a nonmatching query was checked first."),
)
REQUIRED_BOOK_CHECKS = (
    "keyboardTabFocus", "keyboardButtonActivation", "recipeOpenedByKeyboard", "pageKeysNavigation",
    "reducedMotionPersists", "reducedMotionSkipsAnimation", "windowResize", "normalPageAnimationStarts",
    "guiScaleChange", "searchTypingAndFiltering", "widgetBoundsAndOverlap",
)
LIMITATIONS = [
    "The screenshots use synthetic snapshots in the actual Minecraft client renderer; no world was opened.",
    "Fixture counts, earned hearts, operator access and opt-out display do not prove live player behavior.",
    "The 17 headless server GameTests use simulated server-side players with dummy connections and have no screenshots.",
    "Screenshots do not prove headless test success; each scope has its own result record in this run.",
    "Live two-client feeding/sharing, in-world overhead hunger bars, the full Unyielding pack and installed EMI remain unverified.",
    "The packaged-runtime contract requires the exact built production JAR and a separate fixture JAR in disposable hosted runs; no existing world/server or TEST installation is changed.",
    "The confirmed deployment version header does not identify its JVM vendor or operating system; the manifest records the actual hosted vendor separately.",
    "Audible narration has not been evaluated end to end.",
]


def safe_file(root, relative):
    path = root / relative
    return path if path.is_file() and not path.is_symlink() and path.resolve().is_relative_to(root) else None


def read_json(root, relative):
    path = safe_file(root, relative)
    if path is None or path.stat().st_size > 65_536:
        return {}
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        return value if isinstance(value, dict) else {}
    except (OSError, UnicodeError, ValueError):
        return {}


def outcome(key):
    value = os.environ.get(key, "unknown")
    return value if value in {"success", "failure", "cancelled", "skipped"} else "unknown"


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1_048_576), b""):
            digest.update(chunk)
    return digest.hexdigest()


def version_text(value):
    return value if isinstance(value, str) and re.fullmatch(r"[0-9][A-Za-z0-9._+-]{0,79}", value) else None


def vendor_text(value):
    return value if isinstance(value, str) and re.fullmatch(r"[A-Za-z0-9 .,_()+-]{1,96}", value) else None


def fingerprint(value):
    """Project only public artifact identity, never paths or other untrusted fields."""
    value = value if isinstance(value, dict) else {}
    name, digest, size = value.get("file"), value.get("sha256"), value.get("bytes")
    return dict(file=name if isinstance(name, str) and re.fullmatch(r"[A-Za-z0-9_.+-]{1,180}\.jar", name) else None,
                sha256=digest if isinstance(digest, str) and re.fullmatch(r"[0-9a-f]{64}", digest) else None,
                bytes=size if type(size) is int and 0 < size <= 134_217_728 else None)


def read_jar_metadata(path):
    """Independently inspect the exact delivered bytes; runtime JSON cannot redefine their ranges."""
    result = dict(id=None, version=None, dependency_ranges={key: None for key in EXPECTED_RANGES})
    try:
        with zipfile.ZipFile(path) as archive:
            name = "META-INF/neoforge.mods.toml"
            if archive.namelist().count(name) != 1 or archive.getinfo(name).file_size > 65_536:
                return result, False
            metadata = tomllib.loads(archive.read(name).decode("utf-8"))
        mods = metadata.get("mods", [])
        mod = mods[0] if isinstance(mods, list) and len(mods) == 1 and isinstance(mods[0], dict) else {}
        if mod.get("modId") == "nomnomuwu":
            result["id"] = "nomnomuwu"
        result["version"] = version_text(mod.get("version"))
        ranges = result["dependency_ranges"]
        ranges["loader"] = metadata.get("loaderVersion") if metadata.get("loaderVersion") == EXPECTED_RANGES["loader"] else None
        features = metadata.get("features", {}).get("nomnomuwu", {})
        ranges["java"] = features.get("javaVersion") if features.get("javaVersion") == EXPECTED_RANGES["java"] else None
        dependencies = metadata.get("dependencies", {}).get("nomnomuwu", [])
        if not isinstance(dependencies, list) or len(dependencies) != 2:
            return result, False
        for key in ("minecraft", "neoforge"):
            matches = [entry for entry in dependencies if isinstance(entry, dict) and entry.get("modId") == key]
            if (len(matches) == 1 and matches[0].get("versionRange") == EXPECTED_RANGES[key]
                    and matches[0].get("type") == "required" and matches[0].get("side") == "BOTH"):
                ranges[key] = EXPECTED_RANGES[key]
        valid = (metadata.get("modLoader") == "javafml" and result["id"] == "nomnomuwu"
                 and result["version"] == EXPECTED_VERSION and ranges == EXPECTED_RANGES)
        return result, valid
    except (OSError, ValueError, KeyError, AttributeError, UnicodeError, zipfile.BadZipFile):
        return result, False


def read_runtime_proof(root, relative, side, jar, source, provenance, metadata_ok):
    """Fail closed and emit only the narrow, nonidentifying packaged-runtime contract."""
    raw = read_json(root, relative)
    path = safe_file(root, relative)
    errors = []
    java = raw.get("java", {}) if isinstance(raw.get("java"), dict) else {}
    record = dict(schema=1, status="passed" if raw.get("status") == "passed" else "not_verified", side=side,
                  source_commit=source["commit"] if raw.get("source_commit") == source["commit"] else None,
                  source_run_id=source["run_id"] if raw.get("source_run_id") == source["run_id"] else None,
                  minecraft=version_text(raw.get("minecraft")), neoforge=version_text(raw.get("neoforge")),
                  java=dict(feature=java.get("feature") if type(java.get("feature")) is int and 1 <= java["feature"] <= 64 else None,
                            runtime_version=version_text(java.get("runtime_version")), vendor=vendor_text(java.get("vendor"))),
                  production_jar=fingerprint(raw.get("production_jar")), fixture_jar=fingerprint(raw.get("fixture_jar")),
                  source_proof_sha256=sha256(path) if path and path.stat().st_size <= 65_536 else None)
    if (type(raw.get("schema")) is not int or raw["schema"] != 1 or raw.get("status") != "passed"
            or raw.get("side") != side or not raw):
        errors.append("Missing or invalid packaged-runtime proof header.")
    if not record["source_commit"] or not record["source_run_id"]:
        errors.append("Runtime proof does not identify the source commit and run.")
    if (record["minecraft"] != EXPECTED_RUNTIME["minecraft"] or record["neoforge"] != EXPECTED_RUNTIME["neoforge"]
            or record["java"]["feature"] != EXPECTED_RUNTIME["java_feature"]
            or record["java"]["runtime_version"] != EXPECTED_RUNTIME["java_runtime_version"]
            or record["java"]["vendor"] is None or record["java"]["vendor"] != provenance.get("java_vendor")):
        errors.append("Actual Minecraft, NeoForge, or Java runtime differs from the verified target or audited build runtime.")
    if record["production_jar"] != fingerprint(jar) or not all(record["production_jar"].values()):
        errors.append("Loaded production JAR fingerprint differs from the delivered JAR.")
    if (not all(record["fixture_jar"].values()) or record["fixture_jar"]["file"] == record["production_jar"]["file"]
            or record["fixture_jar"]["sha256"] == record["production_jar"]["sha256"]):
        errors.append("A separate, fingerprinted test-fixture JAR was not established.")

    mod = raw.get("mod", {}) if isinstance(raw.get("mod"), dict) else {}
    expected_mod = dict(id="nomnomuwu", version=EXPECTED_VERSION, minecraft_range=EXPECTED_RANGES["minecraft"],
                        neoforge_range=EXPECTED_RANGES["neoforge"], loader_range=EXPECTED_RANGES["loader"], java_range=EXPECTED_RANGES["java"])
    record["mod"] = {key: value if mod.get(key) == value else None for key, value in expected_mod.items()}
    if not metadata_ok or any(mod.get(key) != value for key, value in expected_mod.items()):
        errors.append("Runtime dependency declarations do not match the exact production JAR and target ranges.")

    origin = raw.get("origin", {}) if isinstance(raw.get("origin"), dict) else {}
    entries = origin.get("code_sources", [])
    expected_classes = COMMON_ORIGIN_CLASSES | {FIXTURE_ORIGIN_CLASS} | (CLIENT_ORIGIN_CLASSES if side == "client" else set())
    safe_entries = []
    for entry in entries if isinstance(entries, list) else []:
        if not isinstance(entry, dict) or not isinstance(entry.get("class"), str) or entry["class"] not in expected_classes:
            continue
        expected_archive = record["fixture_jar"]["file"] if entry["class"] == FIXTURE_ORIGIN_CLASS else record["production_jar"]["file"]
        safe_entries.append(dict(**{"class": entry["class"]},
                                 archive=entry.get("archive") if entry.get("archive") == expected_archive else None,
                                 source_kind=entry.get("source_kind") if entry.get("source_kind") in {"jar", "union"} else None,
                                 matches_expected=entry.get("matches_expected") is True,
                                 resource_bytes_match_archive=entry.get("resource_bytes_match_archive") is True))
    record["origin"] = dict(kind="packaged-jar" if origin.get("kind") == "packaged-jar" else None,
                            mod_file_matches_expected=origin.get("mod_file_matches_expected") is True,
                            code_sources=safe_entries)
    if (origin.get("kind") != "packaged-jar" or origin.get("mod_file_matches_expected") is not True
            or not isinstance(entries, list) or len(entries) != len(expected_classes)
            or len(safe_entries) != len(expected_classes)
            or {entry["class"] for entry in safe_entries} != expected_classes
            or not all(entry["archive"] and entry["source_kind"] and entry["matches_expected"]
                       and entry["resource_bytes_match_archive"] for entry in safe_entries)):
        errors.append("Production/fixture code origins are not exclusively the required packaged JARs.")

    allowed_checkpoints = SERVER_CHECKPOINTS if side == "server" else (
        {"client-ready", "client-smoke-complete"} | {"capture:" + identifier for identifier, _, _ in CAPTURES})
    required_checkpoints = allowed_checkpoints if side == "server" else allowed_checkpoints - {"capture:page-turn"}
    checkpoints = raw.get("checkpoints", [])
    safe_checkpoints = [value for value in checkpoints if isinstance(value, str) and value in allowed_checkpoints] if isinstance(checkpoints, list) else []
    record["checkpoints"] = safe_checkpoints
    if (not isinstance(checkpoints, list) or len(checkpoints) != len(safe_checkpoints)
            or len(safe_checkpoints) != len(set(safe_checkpoints)) or not required_checkpoints <= set(safe_checkpoints)):
        errors.append("Runtime proof lacks required interaction/capture completion checkpoints or contains an unknown checkpoint.")
    record["verification"] = dict(status="verified" if not errors else "not_verified", issues=errors)
    return record, not errors, errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--module-root", type=Path, default=Path("nomnomuwu"))
    parser.add_argument("--output", type=Path, help="Destination; defaults to MODULE_ROOT/build/evidence")
    parser.add_argument("--reused-existing-run", action="store_true",
                        help="Label consolidation of existing run evidence; no test or build is performed")
    args = parser.parse_args()
    root = args.module_root.resolve()
    output = args.output.resolve() if args.output else root / "build/evidence"
    if output.exists() and any(output.iterdir()):
        parser.error("Output must be new or empty to prevent stale evidence from being included")
    output.mkdir(parents=True, exist_ok=True)
    (output / "results").mkdir(exist_ok=True)
    issues = []
    allowed_outcomes = {"success", "unknown"} if args.reused_existing_run else {"success"}

    provenance = read_json(root, "build/libs/provenance.json")
    commit = str(provenance.get("commit") or os.environ.get("GITHUB_SHA", ""))
    run_id = str(provenance.get("run_id") or os.environ.get("GITHUB_RUN_ID", ""))
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        commit = None
        issues.append("Valid source commit is missing.")
    if not re.fullmatch(r"[0-9]+", run_id):
        run_id = None
        issues.append("Valid source run ID is missing.")
    if not args.reused_existing_run:
        for key, recorded in (("GITHUB_SHA", commit), ("GITHUB_RUN_ID", run_id)):
            if os.environ.get(key) and os.environ[key] != recorded:
                issues.append("Workflow identity does not match the recorded source provenance.")
    source = dict(repository=REPOSITORY, commit=commit, run_id=run_id,
                  run_url=f"https://github.com/{REPOSITORY}/actions/runs/{run_id}" if run_id else None)

    filename = str(provenance.get("file", ""))
    jar_path = safe_file(root, f"build/libs/{filename}") if re.fullmatch(r"[A-Za-z0-9_.+-]+\.jar", filename) else None
    jar = dict(file=filename if jar_path else None, sha256=sha256(jar_path) if jar_path else None,
               bytes=jar_path.stat().st_size if jar_path else None, related_artifact="NomNomUwU-test-jar")
    jar["matches_source_provenance"] = bool(jar_path and jar["sha256"] == provenance.get("sha256")
                                            and jar["bytes"] == provenance.get("bytes"))
    if not jar["matches_source_provenance"]:
        issues.append("Exact production JAR is missing or does not match source provenance.")
    metadata, metadata_ok = read_jar_metadata(jar_path)
    jar["metadata"] = metadata
    if not metadata_ok or filename != EXPECTED_JAR:
        issues.append("Production JAR identity or declared dependency ranges do not match the exact beta.4 target.")
    source["production_jar"] = jar
    source["target"] = dict(**EXPECTED_RUNTIME, dependency_ranges=EXPECTED_RANGES,
                           basis="User-confirmed deployment version header; hosted runtime must match these versions.")
    source["minecraft"] = version_text(provenance.get("minecraft"))
    source["neoforge"] = version_text(provenance.get("neoforge"))
    source["java"] = provenance.get("java") if type(provenance.get("java")) is int else None
    source["java_runtime_version"] = version_text(provenance.get("java_runtime_version"))
    source["java_vendor"] = vendor_text(provenance.get("java_vendor"))
    source["javac_version"] = "javac 21.0.13.1" if provenance.get("javac_version") == "javac 21.0.13.1" else None
    source["dependency_ranges"] = metadata["dependency_ranges"]
    compiler = provenance.get("compiler_toolchain", {}) if isinstance(provenance.get("compiler_toolchain"), dict) else {}
    source["compiler_toolchain"] = dict(java_language_version=compiler.get("java_language_version")
                                       if type(compiler.get("java_language_version")) is int else None,
                                       java_runtime_version=version_text(compiler.get("java_runtime_version")),
                                       neoforge=version_text(compiler.get("neoforge")))
    provenance_ok = (source["minecraft"] == EXPECTED_RUNTIME["minecraft"] and source["neoforge"] == EXPECTED_RUNTIME["neoforge"]
                     and source["java"] == EXPECTED_RUNTIME["java_feature"]
                     and source["java_runtime_version"] == EXPECTED_RUNTIME["java_runtime_version"]
                     and source["java_vendor"] is not None and source["javac_version"] is not None
                     and provenance.get("version") == EXPECTED_VERSION and provenance.get("class_major_version") == 65
                     and provenance.get("packaged_runtime_required") is True
                     and provenance.get("dependency_ranges") == EXPECTED_RANGES
                     and source["compiler_toolchain"] == dict(java_language_version=21,
                         java_runtime_version=EXPECTED_RUNTIME["java_runtime_version"], neoforge=EXPECTED_RUNTIME["neoforge"]))
    if not provenance_ok:
        issues.append("Audited compiler/runtime provenance does not match Minecraft 1.21.1, NeoForge 21.1.249 and JVM 21.0.13.1+2-LTS.")
    server_proof, server_runtime_ok, server_errors = read_runtime_proof(
        root, "run-gametest/runtime-proof.json", "server", jar, source, provenance, metadata_ok)
    client_proof, client_runtime_ok, client_errors = read_runtime_proof(
        root, "run-client-smoke/runtime-proof.json", "client", jar, source, provenance, metadata_ok)
    issues.extend("Server runtime: " + error for error in server_errors)
    issues.extend("Client runtime: " + error for error in client_errors)
    fixtures_match = server_proof["fixture_jar"] == client_proof["fixture_jar"] and all(server_proof["fixture_jar"].values())
    if not fixtures_match:
        issues.append("Server and client runtime proofs do not identify the same separate fixture JAR.")
    runtime_ok = (server_runtime_ok and client_runtime_ok and fixtures_match and provenance_ok
                  and metadata_ok and jar["matches_source_provenance"] and filename == EXPECTED_JAR)
    source["runtime_verification"] = dict(status="verified" if runtime_ok else "not_verified",
                                         server_proof="results/server-runtime-proof.json", client_proof="results/client-runtime-proof.json",
                                         server_source_proof_sha256=server_proof["source_proof_sha256"],
                                         client_source_proof_sha256=client_proof["source_proof_sha256"],
                                         separate_fixture_matches=fixtures_match)
    source["execution_binding"] = (
        "The exact packaged production JAR was loaded in both disposable server GameTests and client smoke; "
        "code/resource origins, raw SHA-256, byte size, runtime versions and dependency ranges match the delivered artifact. "
        "Test fixtures were loaded from a separate JAR."
    ) if runtime_ok else None

    # Read one fixed source locally. Only numeric result captures are retained, never raw log lines.
    log_file = safe_file(root, "run-gametest/logs/latest.log")
    log = ""
    if log_file:
        with log_file.open("rb") as stream:
            stream.seek(max(0, log_file.stat().st_size - 4_194_304))
            log = stream.read().decode("utf-8", errors="replace")
    completed = re.findall(r"\b(\d+) GAME TESTS COMPLETE IN\s*([0-9]+(?:\.[0-9]+)?)\s*(ms|s)\b", log)
    passed = re.findall(r"\bAll (\d+) required tests passed\b", log)
    failed = re.findall(r"\b(\d+) required tests failed\b", log, flags=re.IGNORECASE)
    headless = dict(expected_required_tests=EXPECTED_TESTS, workflow_step_outcome=outcome("NOM_GAMETEST_OUTCOME"),
                    completed_tests=int(completed[-1][0]) if completed else None,
                    duration_reported=completed[-1][1] if completed else None,
                    duration_unit=completed[-1][2] if completed else None,
                    duration_seconds=float(Decimal(completed[-1][1]) / (1000 if completed[-1][2] == "ms" else 1)) if completed else None,
                    passed_required_tests=int(passed[-1]) if passed else None,
                    failed_required_tests=int(failed[-1]) if failed else None,
                    runtime_proof="results/server-runtime-proof.json", runtime_verified=server_runtime_ok,
                    screenshots=[], scope="Headless server GameTests with simulated server-side player actors; no graphical clients.")
    headless_ok = (headless["completed_tests"] == EXPECTED_TESTS and headless["passed_required_tests"] == EXPECTED_TESTS
                   and not failed and server_runtime_ok and headless["workflow_step_outcome"] in allowed_outcomes)
    headless["status"] = "passed" if headless_ok else "failed" if failed or headless["workflow_step_outcome"] == "failure" else "not_verified"
    headless["result_basis"] = "Allowlisted numeric summaries from the source run's GameTest log."
    if not headless_ok:
        issues.append("Successful completion of all 17 headless tests against the proven packaged JAR was not established.")

    smoke = read_json(root, "run-client-smoke/smoke-result.json")
    # Beta.3 must provide the full illustrated-book contract, including when an existing run is recollected.
    book_suite = True
    specs = CAPTURES if book_suite else LEGACY_CAPTURES
    names = [name for _, name, _ in specs]
    required_names = {name for identifier, name, _ in specs if not (book_suite and identifier == "page-turn")}
    reported = smoke.get("screenshots", [])
    reported = [name for name in reported if name in names] if isinstance(reported, list) else []
    raw_details = smoke.get("captureDetails", [])
    details = {entry["filename"]: entry for entry in raw_details
               if isinstance(entry, dict) and entry.get("filename") in names} if isinstance(raw_details, list) else {}
    raw_checks = smoke.get("checks", {})
    checks = {key: isinstance(raw_checks, dict) and raw_checks.get(key) is True for key in REQUIRED_BOOK_CHECKS} if book_suite else {}
    pages = smoke.get("settingsPagesChecked")
    client = dict(workflow_step_outcome=outcome("NOM_CLIENT_SMOKE_OUTCOME"), passed=smoke.get("passed") is True,
                  worldOpened=smoke.get("worldOpened") if isinstance(smoke.get("worldOpened"), bool) else None,
                  guiWidth=smoke.get("guiWidth") if type(smoke.get("guiWidth")) is int else None,
                  guiHeight=smoke.get("guiHeight") if type(smoke.get("guiHeight")) is int else None,
                  settingsPagesChecked=pages if type(pages) is int and 0 < pages <= 32 else None,
                  suite="illustrated-book-v1" if book_suite else "legacy-layout-smoke", checks=checks,
                  midTurnCapture=smoke.get("midTurnCapture") if smoke.get("midTurnCapture") in {
                      "captured_actual_animation_frame", "not_observed_between_rendered_frames", "not_attempted"} else "not_attempted",
                  reported_screenshots=reported, emi="Absent in this fixture run; installed integration unverified.",
                  runtime_proof="results/client-runtime-proof.json", runtime_verified=client_runtime_ok,
                  scope="Real Minecraft framebuffer captures with synthetic screen snapshots; no world or live server connection.",
                  fixture=dict(triedFoods=5, eligibleFoods=76, bonusHearts=1, nextMilestone=8, hiddenRecipes=23,
                               allowFeeding=False, canConfigure=True))
    scenarios = []
    warnings = []
    for scenario_id, name, description in specs:
        optional = book_suite and scenario_id == "page-turn"
        entry = dict(id=scenario_id, description=description, expected_filename=name, file=None, sha256=None,
                     status="missing", required=not optional, source=source, scope="Client fixture screen; not a gameplay interaction test.")
        detail = details.get(name, {})
        if book_suite:
            for key in ("framebufferWidth", "framebufferHeight", "guiWidth", "guiHeight", "settingsPage"):
                value = detail.get(key)
                if type(value) is int and 0 < value <= 16_384:
                    entry[key] = value
            for key in ("guiScale", "pageTurnProgress"):
                value = detail.get(key)
                if type(value) in (int, float) and math.isfinite(value) and 0 <= value <= 64:
                    entry[key] = value
            for key in ("reducedMotion", "pageTurnActive", "worldOpened", "syntheticSnapshot"):
                if isinstance(detail.get(key), bool):
                    entry[key] = detail[key]
            if detail.get("focusedLabel") in {"Bread", "Next page", "Previous page", "Motion: on", "Motion: reduced",
                                              "Tried", "Discover", "Cookbook", "Together", "Find a food or recipe…",
                                              "Search this chapter. Control F focuses this field."}:
                entry["focusedLabel"] = detail["focusedLabel"]
        else:
            entry.update(guiWidth=client["guiWidth"], guiHeight=client["guiHeight"], guiScale=2)
        path = safe_file(root, f"run-client-smoke/screenshots/{name}")
        if not runtime_ok:
            entry["status"] = "withheld_unverified_packaged_runtime"
        elif book_suite and name not in reported:
            entry["status"] = "not_captured" if optional else "missing"
        elif "capture:" + scenario_id not in client_proof["checkpoints"]:
            entry["status"] = "missing_runtime_capture_checkpoint"
            issues.append(f"Capture {scenario_id} has no matching packaged-runtime checkpoint.")
        elif path and path.stat().st_size <= 16_777_216:
            if client["worldOpened"] is not False:
                entry["status"] = "withheld_unconfirmed_no_world_scope"
            elif book_suite and (entry.get("worldOpened") is not False or entry.get("syntheticSnapshot") is not True):
                entry["status"] = "missing_capture_scope"
            else:
                data = path.read_bytes()
                if len(data) >= 33 and data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR":
                    width, height = struct.unpack(">II", data[16:24])
                    recorded_size = (entry.get("framebufferWidth"), entry.get("framebufferHeight")) if book_suite else (640, 480)
                    if 0 < width <= 16_384 and 0 < height <= 16_384 and (width, height) == recorded_size:
                        destination = output / "screenshots" / name
                        destination.parent.mkdir(exist_ok=True)
                        destination.write_bytes(data)  # Preserve the original PNG bytes without processing.
                        entry.update(file=f"screenshots/{name}", sha256=hashlib.sha256(data).hexdigest(), bytes=len(data),
                                     imageWidth=width, imageHeight=height, status="captured",
                                     loaded_production_jar=fingerprint(jar), runtime_proof="results/client-runtime-proof.json",
                                     runtime_source_proof_sha256=client_proof["source_proof_sha256"])
                    else:
                        entry["status"] = "unexpected_image_dimensions"
                else:
                    entry["status"] = "invalid_png"
        if entry["status"] != "captured":
            (warnings if optional else issues).append(f"Capture {scenario_id}: {entry['status']}.")
        scenarios.append(entry)
    viewports = sorted({(entry.get("guiWidth"), entry.get("guiHeight")) for entry in scenarios
                        if entry["status"] == "captured" and type(entry.get("guiWidth")) is int and type(entry.get("guiHeight")) is int})
    client["logicalViewports"] = [dict(width=width, height=height) for width, height in viewports]
    layout_ok = (all(checks.values()) and {(320, 240), (480, 320), (960, 640)} <= set(viewports)
                 and smoke.get("suite") == "illustrated-book-v1") if book_suite else (client["guiWidth"], client["guiHeight"]) == (320, 240)
    if book_suite:
        focused = next(entry for entry in scenarios if entry["id"] == "cookbook-focus")
        reduced = next(entry for entry in scenarios if entry["id"] == "reduced-motion")
        first_settings = next(entry for entry in scenarios if entry["id"] == "settings-first")
        last_settings = next(entry for entry in scenarios if entry["id"] == "settings-last")
        layout_ok = (layout_ok and focused.get("focusedLabel") == "Bread" and reduced.get("reducedMotion") is True
                     and first_settings.get("settingsPage") == 1
                     and last_settings.get("settingsPage") == client["settingsPagesChecked"])
        turning = next(entry for entry in scenarios if entry["id"] == "page-turn")
        if turning["status"] == "captured" and (turning.get("pageTurnActive") is not True
                or not 0 < turning.get("pageTurnProgress", 0) < 1
                or client["midTurnCapture"] != "captured_actual_animation_frame"):
            issues.append("Mid-turn image is not supported by recorded observed animation state.")
    client_ok = (client["passed"] and client["worldOpened"] is False and layout_ok and client_runtime_ok
                 and client["settingsPagesChecked"] == 8 and required_names <= set(reported)
                 and all(entry["status"] == "captured" for entry in scenarios if entry["required"])
                 and client["workflow_step_outcome"] in allowed_outcomes)
    client["status"] = "passed" if client_ok else "failed" if client["workflow_step_outcome"] == "failure" else "not_verified"
    client["captured_count"] = sum(entry["status"] == "captured" for entry in scenarios)
    client["required_capture_count"] = len(required_names)
    client["planned_capture_count"] = len(names)
    if not client_ok:
        issues.append("Client smoke success against the proven packaged JAR with all required original captures and scoped checks was not established.")
    for key in ("NOM_BUILD_OUTCOME", "NOM_JAR_AUDIT_OUTCOME"):
        if outcome(key) not in allowed_outcomes:
            issues.append(f"{key.removeprefix('NOM_').lower()}: {outcome(key)}.")

    mode = "repackaged-existing-run" if args.reused_existing_run else "same-workflow-run-collection"
    collection_run = os.environ.get("GITHUB_RUN_ID", "")
    collection_run = collection_run if re.fullmatch(r"[0-9]{1,24}", collection_run) else None
    collection_commit = os.environ.get("GITHUB_SHA", "")
    collection_commit = collection_commit if re.fullmatch(r"[0-9a-f]{40}", collection_commit) else None
    manifest = dict(schema_version=2, artifact="NomNomUwU-evidence", source=source,
                    collection=dict(mode=mode, builds_or_tests_performed_by_collector=False,
                                    repository=REPOSITORY, run_id=collection_run, commit=collection_commit,
                                    run_url=f"https://github.com/{REPOSITORY}/actions/runs/{collection_run}" if collection_run else None,
                                    source_run_id=run_id, source_commit=commit, runtime_proofs_verified=runtime_ok,
                                    execution_binding=source["execution_binding"],
                                    description="Reuses original source-run bytes, results and runtime proofs; no rebuild, game launch or repeated checks." if args.reused_existing_run
                                    else "Collected after this workflow's existing build and packaged-runtime checks; the collector performs no tests."),
                    status="complete" if not issues else "incomplete", issues=issues, optional_capture_gaps=warnings, headless=headless,
                    client_smoke=client, visual_scenarios=scenarios, limitations=LIMITATIONS,
                    excluded=["Raw logs", "Worlds and player data", "Launcher identity/authentication data", "Environment dumps", "Unlisted captures"])
    def write_json(relative, value):
        (output / relative).write_text(json.dumps(value, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    write_json("manifest.json", manifest)
    write_json("results/provenance.json", source)
    write_json("results/headless-results.json", headless)
    write_json("results/client-smoke.json", client)
    write_json("results/server-runtime-proof.json", server_proof)
    write_json("results/client-runtime-proof.json", client_proof)
    selected = [f"Server packaged-JAR runtime proof: {server_proof['verification']['status']}.",
                f"Client packaged-JAR runtime proof: {client_proof['verification']['status']}.",
                f"Headless GameTests: {headless['status']}."]
    if completed:
        selected.append(f"{headless['completed_tests']} GAME TESTS COMPLETE IN {headless['duration_reported']} {headless['duration_unit']}.")
    if passed:
        selected.append(f"All {headless['passed_required_tests']} required tests passed.")
    if failed:
        selected.append(f"{headless['failed_required_tests']} required tests failed.")
    selected.append(f"Client fixture smoke: {client['status']}; {client['captured_count']}/{len(names)} planned captures ({len(required_names)} required).")
    (output / "results/selected-results.txt").write_text("\n".join(selected) + "\n", encoding="utf-8")

    rows = []
    for item in scenarios:
        link = f"[{item['expected_filename']}]({item['file']})" if item["file"] else item["expected_filename"]
        dimensions = f"{item.get('imageWidth', '?')}×{item.get('imageHeight', '?')}; GUI {item.get('guiWidth', '?')}×{item.get('guiHeight', '?')}"
        rows.append(f"| {link} | {item['description']} | {dimensions} | {item['status']} |")
    index = ["# NomNomUwU evidence", "", f"**Collection:** {mode}. **Evidence status:** {manifest['status']}.", "",
             manifest["collection"]["description"], "", "## Source build", "",
             f"- Run: {source['run_url'] or 'not established'}", f"- Commit: `{commit or 'not established'}`",
             f"- Exact JAR: `{jar['file'] or 'not established'}` ({jar['bytes']} bytes)",
             f"- JAR SHA-256: `{jar['sha256'] or 'not established'}`",
             f"- JAR matches recorded provenance: `{jar['matches_source_provenance']}`", "",
             source["execution_binding"] or "Packaged-JAR execution binding was not established; captures are withheld until both runtime proofs pass.",
             "", "## Exact runtime and dependency proof", "",
             "Target confirmed from the deployment version header: Minecraft **1.21.1**, NeoForge **21.1.249**, "
             "Java feature **21**, and `java.runtime.version` **21.0.13.1+2-LTS**. The hosted JVM vendor is recorded separately; "
             "no deployment vendor or operating system is inferred.", "",
             f"- Server proof: **{server_proof['verification']['status']}** — [sanitized runtime record](results/server-runtime-proof.json).",
             f"- Client proof: **{client_proof['verification']['status']}** — [sanitized runtime record](results/client-runtime-proof.json).",
             f"- Actual audited hosted vendor: `{source['java_vendor'] or 'not established'}`.",
             f"- Actual audited JVM runtime: `{source['java_runtime_version'] or 'not established'}`; compiler: `{source['javac_version'] or 'not established'}`.",
             "- Required declared ranges: Minecraft `[1.21.1]`, NeoForge `[21.1.249]`, Java `[21,22)`, and javafml loader `[4,)`.",
             "- The collector independently reads the delivered JAR metadata and checks both proofs' code/resource origins, "
             "source run/commit, JAR SHA-256/bytes, runtime versions, fixture identity, and completion checkpoints. "
             "Missing or mismatched proof fails collection; source-set execution cannot substitute for packaged execution.",
             "", "## Original client captures", "",
             f"Client smoke status: **{client['status']}**. Recorded world-opened value: **{client['worldOpened']}**. "
             "Original Minecraft framebuffer bytes are preserved; actual image and logical GUI dimensions are recorded separately for each capture. "
             "The screens use synthetic snapshots without opening a world. Only the first and last settings pages are captured; "
             f"the smoke result reports {client['settingsPagesChecked']} pages checked for widget bounds/overlaps.", "",
             "The displayed 5/76 tried foods, +1 heart, next milestone 8, 23 hidden recipes, opt-out, and operator access "
             "are fixture values. The disabled EMI link is not an installed-EMI test.", "",
             "| Original capture | Scenario and scope | Image / logical GUI | Capture status |", "| --- | --- | --- | --- |", *rows, "",
             "Per-capture SHA-256 values, the exact source run/commit/JAR binding, and the client runtime-proof binding "
             "are in [manifest.json](manifest.json). PNG bytes are copied unchanged only after packaged runtime is verified.", "",
             ("Book smoke checks are recorded separately in the client result: actual keyboard focus/activation, page keys, search filtering, "
              "window resize, GUI-scale change, and reduced-motion preference save/reload and animation suppression. "
              "A mid-turn capture is optional and only counts when a real animated frame was observed; its absence is reported below.")
             if book_suite else "This legacy fixture run predates the illustrated-book keyboard, motion, and resize checks.", "",
             "## Separate headless results — no screenshots", "",
             f"Status: **{headless['status']}**. Required tests reported passed: **{headless['passed_required_tests']}** "
             f"of **{EXPECTED_TESTS}**. These use simulated server players with dummy connections through the actual interaction/event path.", "",
             "See [headless results](results/headless-results.json), [client smoke results](results/client-smoke.json), "
             "and [allowlisted result excerpts](results/selected-results.txt). Raw logs are deliberately excluded.", "",
             "## Limits and remaining visual scenarios", "", *[f"- {value}" for value in LIMITATIONS], "",
             "Future world-based visual checks must capture their actual exercised scenarios and identify their own run. "
             "A fixture/demo capture must never be relabeled as evidence of a headless test or live two-client play.", "",
             "## Missing or failed evidence", "", *([f"- {value}" for value in issues] if issues else ["No required evidence is missing within the declared scopes."]),
             *[f"- Optional: {value}" for value in warnings], ""]
    (output / "index.md").write_text("\n".join(index), encoding="utf-8")
    print(json.dumps(dict(evidence_status=manifest["status"], collection_mode=mode, source_run=run_id,
                          captures=client["captured_count"], headless_status=headless["status"], runtime_verified=runtime_ok, issues=issues)))
    return 0 if not issues else 1


if __name__ == "__main__":
    raise SystemExit(main())
