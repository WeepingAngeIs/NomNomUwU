# Screenshot and test evidence

## Current candidate: beta.2 illustrated cookbook

The beta.2 illustrated book was built and exercised in the existing free
GitHub-hosted workflow. The build, 17 required headless GameTests, and actual
Minecraft client smoke steps passed. The client produced 11 original captures,
reported all 11 UI check flags true, and checked all eight settings pages.

| Provenance | Value |
| --- | --- |
| Source build/test run | [46524310401](https://github.com/WeepingAngeIs/NomNomUwU/actions/runs/46524310401) |
| Tested source commit | [0284944fab0e231d264b12323080e8d59e36c3c6](https://github.com/WeepingAngeIs/NomNomUwU/commit/0284944fab0e231d264b12323080e8d59e36c3c6) |
| Exact production JAR built by that run | `NomNomUwU-1.21.1-neoforge-0.1.0-beta.2.jar` |
| JAR size | 128,730 bytes |
| JAR SHA-256 | `31d7a5c38f841292230288a54bd3ddfbf148e7c77edc96fa5ff597d10cbdbe8e` |
| Environment | Minecraft 1.21.1, NeoForge 21.1.255, Java 21 |

Development tests executed compiled source sets at the tested commit, together
with a disposable fixture mod. The production JAR was built and fingerprinted
by the same run. This is **not** a claim that the packaged production JAR was
installed into an existing world, server, TEST instance, or live client.

## Source-run collection issue and evidence-only reuse

The source run did not finish entirely green: its final evidence-collection
step rejected the headless completion duration. The collector expected a
duration expressed in seconds, while the successful GameTest log reported
**722.3 milliseconds**. It therefore left completion/duration fields unset and
marked the initial evidence index incomplete, despite the successful test step
and the recorded message that all 17 required tests passed.

This was a collection/parser failure after the build and game checks, not a
reported gameplay-test failure. The original client PNGs and client-smoke
result already exist and must be preserved unchanged.

The workflow's evidence-only reuse job consolidates those original captures
and results with the corrected duration interpretation. It collects existing
evidence without rebuilding the JAR or repeating the completed game checks.
Its manifest identifies the **collection run separately from source run
46524310401** and binds each capture to the source commit and exact JAR
fingerprint above. Look in that manifest for the collection run's identifier.

The consolidated artifact is `NomNomUwU-evidence`: original allowlisted PNGs,
an index, per-capture hashes, concise headless results, client-smoke results,
and machine-readable run/commit/JAR provenance. The initial source-run index's
"incomplete" and headless "not_verified" labels describe the parser limitation;
use the corrected reuse manifest to identify the completed collection.

## Original beta.2 client captures

These are real framebuffer captures from the actual Minecraft client renderer.
The screens were populated with synthetic snapshots in a fresh client;
**no world or live server connection was opened**. The displayed 5/76 tried
foods, +1 heart, next milestone of 8, 23 hidden recipes, operator access, and
receiving opt-out are fixture values. They are not measurements of the actual
Unyielding pack or a player's progress.

| Original PNG | Logical GUI | Scenario and scope |
| --- | --- | --- |
| `nomnomuwu-journal-320x240.png` | 320×240 | Compact illustrated journal and Tried foods, with progress, navigation, and receiving/hunger controls. |
| `nomnomuwu-discover-320x240.png` | 320×240 | Discover chapter with categorized hints and concealed food identities. |
| `nomnomuwu-cookbook-320x240.png` | 320×240 | Cookbook Bread row focused through Tab, captured before keyboard activation. |
| `nomnomuwu-recipe-320x240.png` | 320×240 | Revealed Bread recipe opened with Enter. EMI was absent, so its link is disabled. |
| `nomnomuwu-together-320x240.png` | 320×240 | Feed and Share instructions beside the receiving toggle; this is a UI fixture, not a live feeding interaction. |
| `nomnomuwu-settings-320x240.png` | 320×240 | First operator-settings page with the early heart threshold and later percentage milestones. Authority is fixture state. |
| `nomnomuwu-settings-last-320x240.png` | 320×240 | Last settings page after keyboard paging and widget checks across all eight pages; hunger-bar range and visibility settings are shown. |
| `nomnomuwu-reduced-motion-320x240.png` | 320×240 | Reduced motion enabled. Actual preference save/reload and skipped animation were separately asserted. |
| `nomnomuwu-book-spread-480x320.png` | 480×320 | Two-page illustrated book after resizing the real hosted client window. |
| `nomnomuwu-page-turn-480x320.png` | 480×320 | An actual frame observed during the page-curl animation. The captured animation position was not fabricated. |
| `nomnomuwu-cookbook-search-960x640.png` | 960×640 | Cookbook search typed after changing GUI scale; a nonmatching query was checked before the matching query. |

The first eight PNGs have 640×480 physical framebuffer dimensions at GUI scale
2. The two 480×320 logical captures have 960×640 framebuffer dimensions at GUI
scale 2. The final search capture also has a 960×640 framebuffer, at GUI scale
1. Original PNG bytes are retained; physical image dimensions and logical GUI
dimensions are different measurements.

Only the first and last settings pages were captured, although all eight were
checked. The purple/black checkerboard icon on the test meal in the wide
spread belongs to a disposable fixture item whose model/texture is absent.
That fixture item is not part of the shipped production mod.

## Completed client checks

All eleven boolean checks in the client-smoke result are true:

- Keyboard Tab focus, keyboard button activation, and opening a recipe by keyboard.
- Page-key navigation.
- Reduced-motion preference persistence and suppression of page animation.
- Normal page-animation startup.
- Actual window resizing and GUI-scale changes.
- Search typing and filtering, including rejection of a nonmatching query.
- Visible widget bounds and overlap checks.

These are eleven separate flags grouped above for readability. The smoke
result records `passed: true`, `worldOpened: false`,
`settingsPagesChecked: 8`, and all 11 planned captures. The mid-turn frame was
optional in the capture contract and was successfully observed in this run.

Narration text includes chapter/page context, visible entries, control help,
and selected state. Audible narration was not evaluated end to end.

## Separate headless checks: no screenshots

All **17 required server GameTests passed** in the source run. They use two
simulated server-side players with dummy connections through the actual
interaction/event path. Coverage includes feeding, sharing, immediate opt-out,
modded fixture meals, containers, effects, persistence, commands, permissions,
settings validation, and cookbook revelation.

There is no graphical client attached to those headless interactions and no
screenshot of them. Their evidence is the server-step result and allowlisted
log summaries. The separate no-world UI captures do not stand in for headless
interaction evidence.

## Remaining verification limits

Live two-client feeding/sharing, overhead hunger bars during gameplay, full
Unyielding-pack compatibility, and installed EMI integration remain unverified.
The UI fixture's receiving state and operator controls do not establish live
opt-out or permission enforcement; those behaviors have their separate
headless coverage.

Raw launcher/debug logs, player/world data, secrets, and unauthorized assets
are excluded from the consolidated evidence. Future world-based visual checks
must capture the scenarios they actually exercise and identify their own run.
Do not relabel a fixture or demo as proof of live two-client play.

## Historical beta.1 baseline

The earlier flat UI was verified in
[run 46506790692](https://github.com/WeepingAngeIs/NomNomUwU/actions/runs/46506790692)
at [commit 2f9110826dda91fe84c12703c5e401e7529de9b1](https://github.com/WeepingAngeIs/NomNomUwU/commit/2f9110826dda91fe84c12703c5e401e7529de9b1).
Its five original captures were uploaded in `NomNomUwU-verification`;
consolidating them did not rebuild or retest beta.1. That historical evidence
does not verify the beta.2 illustrated book.

Historical JAR: `NomNomUwU-1.21.1-neoforge-0.1.0-beta.1.jar`, 101,039 bytes,
SHA-256 `a54cc715de5cb977843f7d2880a88bc0938b1092e40870ec7434731d2b4f53c0`.
