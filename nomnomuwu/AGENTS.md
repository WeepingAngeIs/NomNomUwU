# NomNomUwU verification and screenshot evidence

Keep this project in the supplied `WeepingAngeIs/NomNomUwU` repository, its own
`nomnomuwu/` module, and the `codex/nomnomuwu-neoforge-1.21.1` branch. Build and run
Minecraft tests only on the existing free, standard GitHub-hosted workflow.
Do not build locally, change the chat's selected model, install into live or TEST,
alter an existing world/server, merge to the default branch, release, or publish.
If an upload to this existing isolated branch is denied, stop at that boundary
and report it. Do not change visibility, switch repositories or upload routes,
or publish elsewhere to work around the denial.

## Exact beta.3 deployment target and packaged runtime

The user-confirmed deployment version header is Minecraft **1.21.1**, NeoForge
**21.1.249**, Java feature **21**, and `java.runtime.version`
**21.0.13.1+2-LTS**. Build and verify against this exact target. Do not infer the
deployment JVM vendor or operating system, substitute the old 21.1.255 test
target, require a server upgrade, or add old-heart migration/reset behavior.
Preserve the illustrated cookbook, cooperative features, and local reduced
motion while completing this compatibility work.

Runtime verification must load the built production JAR plus a separate built
fixture JAR. Do not substitute main-source output directories or source-set
mod loading for a packaged-JAR check. Audit the same production bytes before
and after runtime checks. Require sanitized `runtime-proof.json` files from
both `run-gametest/` and `run-client-smoke/`, covering actual code/resource JAR
origins, raw SHA-256 and bytes, source commit/run, actual runtime versions,
declared ranges, fixture identity, and completion checkpoints. Required ranges
are Minecraft `[1.21.1]`, NeoForge `[21.1.249]`, Java `[21,22)`, and javafml
loader `[4,)`.

The evidence collector must independently check the delivered JAR metadata
and both runtime proofs. Fail on missing or mismatched proof. Set packaged
`execution_binding` and bind screenshots to the production JAR only after the
proofs pass. Emit only allowlisted public artifact/runtime metadata; exclude
absolute code-source paths, launch arguments, identity data, and raw logs.
Record the exact new run and JAR fingerprint in the manifest when established;
never reuse historical source-set evidence as proof of this packaged target.

## Evidence scope and preservation

For each future verification batch, consolidate evidence in the workflow's
`NomNomUwU-evidence` artifact. Capture original screenshots from the actual
Minecraft client for the important visual scenarios being exercised: journal,
cookbook/revealed recipes, server settings, and feeding/sharing/opt-out/hunger
displays when a world-based visual scenario is available. Preserve the original
captures unchanged; identify every scenario, tested commit or exact JAR hash,
and Actions run. Include the evidence index and machine-readable provenance.

Headless server checks have results/log excerpts and **no screenshot**. A
separate visual fixture or demo must identify its own run and scope; never use
it as proof that a headless interaction test passed. Current client smoke
screens use synthetic snapshots and open no world. They do not verify live
two-client feeding, hunger-bar rendering in a world, or installed EMI behavior.

Reuse existing evidence; do not rerun completed jobs solely to repeat captures.
Exclude player/world data, secrets, raw launcher/debug logs, and unauthorized
assets. Use disposable test fixtures and allowlisted result excerpts. Report
missing captures or unverified scenarios honestly. See `EVIDENCE.md`.

## Connected beta.3 batch

The authorized connected-client batch reuses the exact production artifact from
green run `46535644330`, source `f31c4f260408174974a97be2b52fefbd4d196582`:
128,750 bytes, SHA-256
`57d5e88ed0076ed64ecde48ad905c8162b7c9c20ad15f157c4bafa2797cd6c1a`.
Do not rebuild or modify production for this batch. Compile only the separate
`connected` fixture source set against that archive. Use the existing workflow's
`connected-beta3` job (commit marker `[connected-beta3]`) and standard free
GitHub-hosted runner. Check for active runs before uploading/starting another.

The disposable dedicated server binds only runner loopback. Two separate full
Minecraft clients must connect through TCP; dummy connections and FakePlayers
do not satisfy this batch. Inputs must use normal client key bindings and book
controls. Server fixture setup may place the new fixture players and meals,
but may not seed discovered foods, award hearts, invoke production meal
handlers directly, or inject synthetic journal snapshots. Preserve no worlds,
player records, accounts or raw logs in the evidence artifact.

Reuse the earlier 17 headless tests and 11 synthetic UI captures with their
original provenance. New world/book captures belong to the connected run and
must be original PNGs bound to all three matching runtime proofs. Keep the
production build commit distinct from the new harness commit. No exact approved
EMI artifact is known for this batch; do not substitute a current public release
or claim that absence checks verify installed EMI.
