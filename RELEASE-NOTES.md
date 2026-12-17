# MobSpawnFilter v0.1.0 — Release notes

First public release candidate, prepared 2026-12-17. Technical release
approval (ChatGPT final review, PASS) was given on 2026-12-17; the
actual publication steps are tracked in PUBLISH-CHECKLIST.md.

## What it does

MobSpawnFilter blocks **natural** spawns of chosen mob types inside
selected cuboid zones on a Paper server, and overrides slime chunks
per chunk (ON/OFF/AUTO).

- Per-zone blocked-mob lists (`/msf create base SLIME CREEPER`,
  `/msf mob add|remove|list`). Overlapping zones: any containing zone
  blocking the type cancels the spawn.
- Only the NATURAL spawn reason is filtered. Spawners, spawn eggs,
  `/summon`, breeding, mob splitting and event spawns (raids, pillager
  patrols) are unaffected. Existing mobs are left alone. No block
  protection, no entry restriction.
- Slime-chunk overrides per chunk: `OFF` stops natural slime spawns in
  the chunk; `ON` emulates a slime chunk with the plugin's own spawn
  attempts (vanilla's seed-based determination cannot be rewritten by
  a plugin); `AUTO` removes the override. Precedence: server/world
  spawn restrictions > zone block > chunk OFF > chunk ON > vanilla.
- The ON engine respects world spawn restrictions (`doMobSpawning`,
  per-world monster spawn limit / spawn interval), never force-loads
  chunks or entities, examines a bounded rotating subset of ON chunks
  per pass (`max-chunks-per-pass`), and gates its additional spawns by
  per-chunk slime/hostile caps. The caps are a spawn gate, not a hard
  standing-population limit: movement, splitting and other routes can
  push the in-chunk count above the configured value.
- Zone storage (`zones.yml`, schema-version 3) with atomic saves,
  rollback on save failure, write suspension after a corrupt reload,
  and migration from schema-2 and legacy SlimeFreeZone files.

## Supported environment

- **Paper 1.21.1, Java 21** — verified target (full F01–F10 suite).
- Also verified with the same jar (2026-12-17, isolated boot + basic
  commands; Bot player-path checks where noted): **Paper 1.21.4** and
  **Paper 1.21.11** (Java 21, Bot checks passed), **Paper 26.3**
  (Java 25 as required by Paper 26.3, console smoke only) and
  **Spigot 1.21.1** (Java 21, Bot checks passed).
- **WorldEdit 7.3.9 optional** (wand selection, bulk chunk overrides).
  Without WorldEdit, built-in `pos1`/`pos2` corners and current-chunk
  overrides work; both configurations are verified on Paper 1.21.1.
- Unverified: other Minecraft versions (including other 1.21.x
  releases), FAWE, Purpur. **Folia is not supported.**

## Known unverified items (accepted for v0.1.0)

- Swamp-surface slime suppression by chunk `OFF` — same NATURAL-spawn
  cancellation verified directly on a vanilla slime chunk, but no
  swamp-surface baseline could be observed, so swamp suppression is
  unverified by direct observation.
- Real-client visual confirmation of the `show` particle outline,
  WorldEdit wand interaction and admin tab-completion rendering
  (verified indirectly via bots, not visually).
- Performance is designed to stay light for typical zone/chunk counts
  (per-world zone scan, bounded rotating engine passes), but no
  performance guarantee is made for very large counts.

## Verification summary

- JUnit: 61 tests, all passing, 0 skipped.
- Isolated Paper 1.21.1 / Java 21 smoke: 47/47 PASS on the final jar.
- Compatibility smoke (2026-12-17, same jar): Paper 1.21.4-232,
  Paper 1.21.11-133, Paper 26.3-277 (Java 25) and Spigot 1.21.1
  (BuildTools) all boot, enable, answer help/list/chunk list/reload
  and stop cleanly with no SEVERE/plugin exceptions. Bot checks
  (pos1/pos2, zone create/mob add/remove, chunk ON/OFF/AUTO, check)
  passed on Paper 1.21.4, Paper 1.21.11 and Spigot 1.21.1; the
  26.3 Bot check was not run (mineflayer has no 26.3 protocol).
- Bot player-path tests: zone suppression/resume, chunk ON spawning in
  a non-slime chunk, OFF/AUTO and precedence, world spawn-restriction
  compliance, bulk chunk operations with the 256-chunk limit,
  pos1/pos2 without WorldEdit, spectator-only stop, non-NATURAL paths
  untouched, persistence across restarts (see REPORT.md, F01–F10).

## History (release candidates)

- **0.1.0-rc.1** (2026-12-16): generalization from the SlimeFreeZone
  prototype to per-zone blocked mobs, slime-chunk ON/OFF overrides,
  review fixes R01–R03 (reload write suspension, atomic-save refusal,
  UUID binding only after save success). JUnit 48, smoke 40/40.
- **0.1.0-rc.2** (2026-12-17): review fixes R04–R08 (world spawn
  restrictions in the ON engine, size-aware spawn footprint, Enemy
  cap counting, bounded rotating engine passes, schema-3 required
  sections), engine split into `SlimeChunkEngine`. JUnit 59,
  smoke 47/47.
- **0.1.0-rc.3** (2026-12-17): review fixes R09–R10 (per-world spawn
  limit/interval, ON-chunk list caching), bot player-path tests
  (53/56, P0 all PASS), final release verification F01–F10.
  JUnit 61, smoke 47/47.
- **0.1.0** (2026-12-17): version bump and release documentation only;
  no Java source or config-value changes from rc.3.

## License

GPL-3.0-or-later. Copyright (C) 2026 Lakuna. See [LICENSE](LICENSE).
WorldEdit is a separate GPLv3 project, used only as an optional
`provided` runtime dependency and not bundled in the jar.
Corresponding source is this repository.
