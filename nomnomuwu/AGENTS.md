# NomNomUwU verification and screenshot evidence

Keep this project in the supplied `WeepingAngeIs/NomNomUwU` repository, its own
`nomnomuwu/` module, and the `codex/nomnomuwu-neoforge-1.21.1` branch. Build and run
Minecraft tests only on the existing free, standard GitHub-hosted workflow.
Do not build locally, change the chat's selected model, install into live or TEST,
alter an existing world/server, merge to the default branch, release, or publish.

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
