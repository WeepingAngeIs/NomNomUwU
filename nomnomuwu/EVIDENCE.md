# Screenshot and test evidence

## Original beta.1 baseline

- Hosted run: https://github.com/WeepingAngeIs/NomNomUwU/actions/runs/46506790692
- Tested commit: `2f9110826dda91fe84c12703c5e401e7529de9b1`
- JAR: `NomNomUwU-1.21.1-neoforge-0.1.0-beta.1.jar` (101,039 bytes)
- JAR SHA-256: `a54cc715de5cb977843f7d2880a88bc0938b1092e40870ec7434731d2b4f53c0`
- The original run uploaded its captures in `NomNomUwU-verification`.
- The current consolidation reuses those original bytes and results; it is not
  a new test run or a rebuilt JAR.

## Original client captures

All five images are real 640×480 Minecraft framebuffer captures at GUI scale 2
(320×240 logical GUI). They show the actual mod screens with synthetic test
snapshots in a fresh client. No world was opened. The fixture counts and
operator/opt-out states are display examples, not real player progress.

| Original PNG | Scenario and scope |
| --- | --- |
| `nomnomuwu-journal-320x240.png` | Tried-food journal, progress, navigation, and receiving/hunger toggles. The displayed opt-out is fixture state. |
| `nomnomuwu-cookbook-320x240.png` | One revealed bread entry and hidden-recipe count in the cookbook fixture. |
| `nomnomuwu-recipe-320x240.png` | Revealed bread recipe and disabled EMI link because EMI was not installed. |
| `nomnomuwu-settings-320x240.png` | First settings page: early heart threshold and later percentage milestones. Operator access is fixture state. |
| `nomnomuwu-settings-last-320x240.png` | Last settings page: hunger-bar range and visibility. This is not an overhead hunger-bar gameplay capture. |

The client smoke passed and checked widget bounds/overlaps on all eight settings
pages. Only the first and last settings pages were captured.

## Headless checks: no screenshot

The same Actions job separately ran 17 required server GameTests, all passing.
They use two simulated server-side players with dummy connections through the
actual interaction/event path. Coverage includes feeding, sharing, opt-out,
modded fixture meals, containers, effects, persistence, commands, permissions,
settings validation, and cookbook revelation. There is no graphical client
attached to those tests and no screenshot of those interactions.

Live two-client play, overhead hunger bars during gameplay, full Unyielding-pack
compatibility, and installed EMI integration remain unverified. The client
fixture images do not close these gaps.

## Future batches

The beta.2 cookbook addendum extends the actual-client capture set to the book
tabs, revealed recipe, shared-meal controls, settings, keyboard focus, reduced
motion, and multiple GUI sizes/scales. Its artifact manifest identifies the
new tested commit, exact JAR, run, viewport, and scope for each capture. The
beta.1 run above is historical evidence and is not proof of the new book UI.

The existing workflow now collects one `NomNomUwU-evidence` artifact using
`scripts/collect_evidence.py`. It contains original allowlisted PNGs, an index,
per-capture hashes, concise headless results, client-smoke results, and exact
run/commit/JAR provenance. Missing or failed steps are labeled explicitly.
Raw debug/launcher logs and world/player data are excluded.

The earlier evidence-collection change did not rebuild or retest beta.1. The
cookbook visual addendum requires a new hosted build and client verification;
use that new run's manifest and JAR fingerprint for beta.2.
