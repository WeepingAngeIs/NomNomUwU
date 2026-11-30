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


REPOSITORY = "WeepingAngeIs/NomNomUwU"
EXPECTED_TESTS = 17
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
    "Development runs execute compiled source sets plus a test-only fixture mod; they do not install the production JAR.",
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
    source["production_jar"] = jar
    source["minecraft"] = "1.21.1"
    source["neoforge"] = "21.1.255"
    source["java"] = 21
    source["execution_binding"] = "Compiled source sets at this commit; production JAR fingerprinted from the same run."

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
                    screenshots=[], scope="Headless server GameTests with simulated server-side player actors; no graphical clients.")
    headless_ok = (headless["completed_tests"] == EXPECTED_TESTS and headless["passed_required_tests"] == EXPECTED_TESTS
                   and not failed and headless["workflow_step_outcome"] in {"success", "unknown"})
    headless["status"] = "passed" if headless_ok else "failed" if failed or headless["workflow_step_outcome"] == "failure" else "not_verified"
    headless["result_basis"] = "Allowlisted numeric summaries from the source run's GameTest log."
    if not headless_ok:
        issues.append("Successful completion of all 17 headless tests was not established.")

    smoke = read_json(root, "run-client-smoke/smoke-result.json")
    book_suite = smoke.get("suite") == "illustrated-book-v1" or not args.reused_existing_run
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
        if book_suite and name not in reported:
            entry["status"] = "not_captured" if optional else "missing"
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
                                     imageWidth=width, imageHeight=height, status="captured")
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
    client_ok = (client["passed"] and client["worldOpened"] is False and layout_ok
                 and client["settingsPagesChecked"] is not None and required_names <= set(reported)
                 and all(entry["status"] == "captured" for entry in scenarios if entry["required"])
                 and client["workflow_step_outcome"] in {"success", "unknown"})
    client["status"] = "passed" if client_ok else "failed" if client["workflow_step_outcome"] == "failure" else "not_verified"
    client["captured_count"] = sum(entry["status"] == "captured" for entry in scenarios)
    client["required_capture_count"] = len(required_names)
    client["planned_capture_count"] = len(names)
    if not client_ok:
        issues.append("Client smoke success with all required original captures and scoped checks was not established.")
    for key in ("NOM_BUILD_OUTCOME", "NOM_JAR_AUDIT_OUTCOME"):
        if outcome(key) not in {"success", "unknown"}:
            issues.append(f"{key.removeprefix('NOM_').lower()}: {outcome(key)}.")

    mode = "repackaged-existing-run" if args.reused_existing_run else "same-workflow-run-collection"
    manifest = dict(schema_version=1, artifact="NomNomUwU-evidence", source=source,
                    collection=dict(mode=mode, builds_or_tests_performed_by_collector=False,
                                    description="Reuses original run bytes and results; no new run or rebuilt JAR." if args.reused_existing_run
                                    else "Collected after this workflow's existing build and checks; the collector performs no tests."),
                    status="complete" if not issues else "incomplete", issues=issues, optional_capture_gaps=warnings, headless=headless,
                    client_smoke=client, visual_scenarios=scenarios, limitations=LIMITATIONS,
                    excluded=["Raw logs", "Worlds and player data", "Launcher identity/authentication data", "Environment dumps", "Unlisted captures"])
    def write_json(relative, value):
        (output / relative).write_text(json.dumps(value, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    write_json("manifest.json", manifest)
    write_json("results/provenance.json", source)
    write_json("results/headless-results.json", headless)
    write_json("results/client-smoke.json", client)
    selected = [f"Headless GameTests: {headless['status']}."]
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
             source["execution_binding"], "", "## Original client captures", "",
             f"Client smoke status: **{client['status']}**. Recorded world-opened value: **{client['worldOpened']}**. "
             "Original Minecraft framebuffer bytes are preserved; actual image and logical GUI dimensions are recorded separately for each capture. "
             "The screens use synthetic snapshots without opening a world. Only the first and last settings pages are captured; "
             f"the smoke result reports {client['settingsPagesChecked']} pages checked for widget bounds/overlaps.", "",
             "The displayed 5/76 tried foods, +1 heart, next milestone 8, 23 hidden recipes, opt-out, and operator access "
             "are fixture values. The disabled EMI link is not an installed-EMI test.", "",
             "| Original capture | Scenario and scope | Image / logical GUI | Capture status |", "| --- | --- | --- | --- |", *rows, "",
             "Per-capture SHA-256 values and the exact source run/commit/JAR binding are in [manifest.json](manifest.json).", "",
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
                          captures=client["captured_count"], headless_status=headless["status"], issues=issues)))
    return 0 if not issues else 1


if __name__ == "__main__":
    raise SystemExit(main())
