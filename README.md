# NomNomUwU

Standalone food discovery, lasting bonus hearts, and player feeding targeting **Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21**, with the exact JVM runtime **21.0.13.1+2-LTS** used for beta.3 verification. This target comes from the deployment version header Anya confirmed; its JVM vendor and operating system are not inferred. The implementation and small UI assets are newly authored for this project. There is no dependency on Cobblemon Unyielding, the weapon enhancement project, or another food-variety mod.

The isolated Gradle module is `nomnomuwu/`. Development is on `codex/nomnomuwu-neoforge-1.21.1`; the initial default branch is retained. This is a test beta, not a published release.

## Play

| Action | Control |
| --- | --- |
| Open food journal / cookbook | **J** (rebindable), `/nom`, or `/nom journal` |
| Feed another player | Right-click them while holding a supported food |
| Deliberately split one meal | Sneak + right-click another player while holding food |
| Stop receiving all meals immediately | Journal's receiving-meals toggle or `/nom allowfeeding off` |
| Allow meals again | `/nom allowfeeding on` |
| Hide hunger bars on your screen | Journal's local hunger-display toggle |
| Reduce page animation | Journal's **Motion: on / Motion: reduced** button; saved locally |
| Open the operator settings screen | `/nom settings` |

Nearby strangers may feed you by default. A first-login notice explains this and provides a clickable opt-out. Your preference persists through death and server restarts, applies to both feeding and sharing, and is read again for every attempted meal. Changing the server's default does not overwrite existing players' choices.

The normal interaction must have a clear line of sight and be within 3 blocks by default. It reserves one held food only after checking both players, consent, food support, range, hunger, and the cooldown. Default cooldown is one second for both participants. Refused attempts do not consume food. Clients cannot supply a target, nutrition amount, discovery award, or heart award through the journal protocol.

## Food discovery and hearts

Each eligible item ID counts once per player. Eating normally, being fed, and sharing can each provide a first taste. Repeating the same item does not add progress. Item component variants of the same item ID share one discovery.

Default milestones are **3 distinct foods**, followed by **10%, 20%, 35%, 50%, 70%, and 90%** of the server's eligible food catalog, rounded up. Thresholds are sorted and deduplicated and never precede the first milestone. Each pays **one permanent bonus heart**. For a hypothetical catalog of 100 foods, that means 3, 10, 20, 35, 50, 70, and 90 foods, for seven additional hearts in total.

The catalog is built from the server's registered vanilla and modded items, using each item's default food properties. It is not an audit of which recipes are obtainable. Operators can exclude item IDs and entire mod namespaces and choose a minimum nutrition value. Foods that exist only as component-created or player-dependent variants, with no edible default item stack, are not independently enumerated. Unreadable default properties are skipped with a server log entry. These limitations keep the milestone denominator stable and understandable.

Rewards, actual tasted-food IDs, adjustments, consent, cooperative progress, and half-nutrition remainders are saved by player UUID in the world's `data/nomnomuwu.dat`. Earned and operator-granted hearts survive death and rejoining. Only this mod's namespaced max-health modifier is managed; base health and other mods' modifiers are preserved. Minecraft's maximum-health attribute limits still apply. Milestone identities use their ordered positions, so switching between generated and explicit thresholds does not pay the same milestone slot twice.

There is no old-heart migration, automatic world reset, or automatic replacement of another mod's saved data. Before any future rollout, the old food-heart feature needs to be disabled separately to prevent two systems granting rewards. That integration is outside this test module.

## Journal and cookbook

The journal has **Tried**, **Discover**, **Cookbook**, and **Together** tabs, search and paging, effective progress, current bonus hearts, and the next threshold. Unknown foods are grouped by source-mod category with discovery hints by default. The server can reveal untried names instead.

The illustrated cookbook introduced in beta.2 is preserved in beta.3:
cream paper, a plum binding with stitched trim, pastel bookmark controls, and
new food illustrations drawn directly by the client. It uses a two-page spread
when the logical GUI is at least 440×280, and a compact single page at smaller
sizes. Text keeps its normal Minecraft size. The recipe and operator settings
screens use the same book treatment.

Page changes have a brief 180 ms paper-corner curl. **Reduced motion** disables
the turn animation immediately and is remembered alongside the local hunger-bar
preference. Interactive positions remain fixed during animation. Keyboard focus
is visibly outlined, and recipe entries are keyboard-activatable controls.
These presentation preferences do not change server progression or permissions.
See [artwork provenance](nomnomuwu/ARTWORK.md) for the inspected reference and
original artwork scope.

Use **Ctrl+F** to focus search, **Tab / Shift+Tab** to navigate controls, and
**Enter / Space** to open a focused revealed recipe. Outside the search field,
**Left / Right / Page Up / Page Down** turn pages, **Home / End** jump to the
first or last page, and **1–4** select a chapter. Recipe details also support
arrow keys, Page Up / Page Down, Home / End, and Escape back to the cookbook.
Together puts the feeding and sharing instructions before its achievement list.

The cookbook reveals a food's static server recipes after that player tastes its output. Untasted recipe ingredients and output IDs are not included in the journal snapshot. Revealed entries list ingredient alternatives, recipe type, and output amount. Complex machinery, custom recipe conditions, and recipes with dynamic outputs may still need that mod's own interface.

If EMI is installed, a revealed entry offers an optional link to its exact recipe, with a result-item fallback. EMI is not a required dependency. **This cookbook's discovery rule does not hide recipes in EMI, JEI, REI, vanilla recipe data, or other interfaces.** The project does not promise secrecy in third-party recipe viewers.

## What a shared meal does

One offered food is consumed. Each participant receives half the food's nutrition and half its stored saturation, subject to normal hunger/saturation capacity. Both can receive their own first taste. Odd nutrition values keep a persistent half-point remainder for each player: sharing a 5-point meal grants 2 hunger points plus a stored half; another 5-point shared meal grants 3 points. No whole hunger point is duplicated.

A supported bowl/bottle conversion is returned **once to the giver**, or dropped by the giver if inventory space is unavailable. Crafting remainders are not guessed to be eating remainders. Both players receive shared-meal participation credit. Feeding achievements occur at 1/10/50 meals offered; shared-meal achievements occur at 1/10/25 meals shared. These achievements grant no hearts, avoiding a repeat-feeding heart farm.

## Food safety and compatibility

Normal self-eating keeps its original behavior. Social feeding supports ordinary data-driven foods whose consumption method is the standard item implementation, including vanilla foods with bowl conversions. For a full meal, approved standard beneficial effects are captured and applied once to the recipient through Minecraft's native eating path. The checked food properties and effects are frozen before use so a dynamic callback cannot change them between validation and consumption.

Harmful effects, custom mod effects, arbitrary custom consumption methods, unusual conversions, and invalid/extreme nutrition values are refused with feedback. Sharing additionally requires effect-free food with the same nutrition for both players. Suspicious stew, chorus fruit, honey's custom curing behavior, and unreviewed special mod foods should be eaten normally. This is intentional explicit compatibility, not a claim that every modded food can be safely split. A mod with ordinary food components is supported without a hard dependency.

Accepted interaction ranges are 0.5–6 blocks; nutrition is limited to 1–40 and stored saturation to finite 0–20 for social meals. These checks are separate from which foods qualify for discovery through normal eating. Unexpected exceptions in another mod's global eating hooks are logged; a meal already reserved for an effect is not refunded, preventing duplicate effects. Full-pack behavior is a separate validation step.

Hunger bars show only nearby, visible players with a clear line of sight. The default is the player you are aiming at, within 8 blocks; operators can choose nearby/all-in-range or off. Each viewer can persistently hide bars locally. Bars do not reveal invisible or spectator players through walls, and stale data expires.

## One server settings screen

`/nom settings` is operator level 2 only. It contains first milestone, percentage thresholds, optional explicit food-count thresholds, hearts per milestone, minimum nutrition, item/namespace exclusions, undiscovered-name visibility, feeding/sharing switches, new-player consent default, interaction range, cooldown, hunger-bar range and visibility. All fields are submitted together and validated atomically on the server. An invalid field leaves all settings unchanged. The safe-special-food policy cannot be switched off.

The server saves settings with the world, making the screen the single source of truth. Config and data reloads rebuild the relevant catalog, reconsider eligible milestones, and preserve existing heart awards and personal opt-outs.

## Operator commands and percentage semantics

These intuitive names are the implemented beta interface, chosen for this project rather than assumed to be previously approved syntax. Brigadier supplies command/player/selector completion and server permission checks.

| Command | Meaning |
| --- | --- |
| `/nom hearts add <players> <amount>` | Add a positive finite number of permanent **hearts**, independent of food history; 1 heart = 2 health points. |
| `/nom progress set <players> <0..100>` | Set effective progress to the nearest whole food count represented by that percentage of the current eligible catalog. |
| `/nom progress add <players> <-100..100>` | Add or subtract **percentage points of the whole catalog**, then round and clamp effective progress between zero and catalog size. |

Examples: `/nom hearts add @s 2`, `/nom progress set @s 50`, `/nom progress add @s 10`.

On a 200-food catalog, `set 50` means 100 effective foods. `add 10` adds 20 effective foods; it does not multiply current progress by 1.10. Adjustments are stored as a food-count offset from actual eligible tastes. Later catalog changes keep that offset, not the original percentage. Actual tasted-food history remains truthful, so admin progress does not unlock undiscovered cookbook recipes. Lowering progress does not revoke already-earned hearts.

## Hosted builds and verification

Screenshot scope, the current tested build, and the standing evidence policy are
recorded in [the evidence index](nomnomuwu/EVIDENCE.md). Future verification
batches collect original screenshots and scoped results together in the named
`NomNomUwU-evidence` artifact; headless checks explicitly have no screenshot.

The checked-in workflow uses **standard `ubuntu-latest` GitHub-hosted runners in this public repository**, pinned Amazon Corretto with `java.runtime.version=21.0.13.1+2-LTS`, Gradle 8.14.3, ModDevGradle 2.0.149, and **NeoForge 21.1.249**. The hosted vendor is recorded as a property of that test runtime, not of the user's deployment. The compiler toolchain is recorded and checked as well as the running JVM.

Beta.3 declares exact Minecraft `[1.21.1]` and NeoForge `[21.1.249]` dependencies, Java feature range `[21,22)`, and javafml loader range `[4,)`. Later NeoForge versions are not claimed by these closed metadata ranges. No server upgrade is part of this work.

The workflow builds the production module and a separate fixture JAR, then loads the **actual packaged production JAR** into both the disposable server GameTests and the no-world client smoke. Main-source class directories must not substitute for the production JAR in these runtime checks. The before/after JAR audit establishes unchanged bytes. Separate sanitized server/client proofs must match its raw SHA-256, byte size, loaded code/resource origins, actual Minecraft/NeoForge/JVM versions, dependency ranges, source commit/run, and test or capture checkpoints. Missing or mismatched proof fails evidence collection; packaged execution is not asserted until both proofs pass.

The new source run and exact beta.3 JAR fingerprint belong in its complete evidence manifest once the hosted checks finish. Historical beta.2 evidence used NeoForge 21.1.255 and compiled source sets; it does not establish packaged-JAR compatibility with the exact beta.3 target. No result ID or success is assumed in advance. The workflow does not use paid/larger runners, local builds, or an existing server/world.

The production JAR audit rejects bundled test classes, the test mod namespace, and nested JAR dependencies. A successful run uploads the test JAR, source JAR, SHA-256/byte-size provenance, and scoped screenshot/result evidence, including the two runtime proofs. Original screenshot bytes and their hashes are retained. The evidence artifact excludes raw code-source paths, debug/launcher logs, and saved player/world data. There is no release, default-branch merge, publishing task, or live installation step.

Tests exercise the actual `Player.interactOn` / NeoForge event path using two server-side player actors with dummy connections. They cover stranger feeding, immediate persistent opt-out, sharing, odd values, duplicate/offhand calls, cooldown, containers, modded fixture food, special/harmful refusal, native beneficial effects, malformed food values, retained hearts/preferences, operator checks, percentage semantics, settings atomicity, and cookbook revelation. This is server interaction coverage; it does not by itself establish two-client latency/rendering behavior or compatibility with the whole Cobblemon Unyielding pack.

## Initial balance suggestions

Start with one heart at 3 foods and the adaptive seven-milestone curve. Exclude inaccessible/admin-only items and any namespace that floods the catalog with near-identical snacks. If the catalog includes many difficult foods, move the final threshold from 90% to 70–80% before increasing the reward. Keep cooperative achievements cosmetic so playing together helps discovery without letting repeat meals generate unlimited health.
