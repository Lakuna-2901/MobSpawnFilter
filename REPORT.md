# MobSpawnFilter v0.1.0-rc.2 — R04–R08 review-fix report

Date: 2026-12-17 (JST). Release candidate only: **not published,
production/Kingdom untouched.** Source is pushed to the **private**
repository Lakuna-2901/MobSpawnFilter (rc.1 commit
`6fe75b920ffe71d2db31519cc1b475863c53b0bd`; rc.2 commit in the push
that carries this report). The jar is not in the repository.
SlimeFreeZone rc.1 artifacts are preserved untouched as the slime-only
prototype.

Background: ChatGPT re-reviewed rc.1 from the private repository on
2026-12-17: PARTIAL (publish held), R01–R03 and the Mob generalization
PASS (static review), slime-chunk ON/OFF approved as a formal spec, and
must-fix R04–R08 with rc.2 transition approved. RappiDappi approved
starting the rc.2 fixes the same day. This report covers R04–R08, the
accompanying documentation/display items, and optional N13.

## R04–R08 status

- **R04 world-setting compliance** — Done. The ON engine now computes a
  per-world gate once per pass (`SlimeChunkEngine.worldGate` +
  `SpawnRules.engineWorldGateOk` / `playerEligible`): environment
  NORMAL, not Peaceful, `doMobSpawning` gamerule on, world allows
  monsters (`World#getAllowMonsters`), server monster spawn limit not
  zero, and at least one eligible player (alive, not spectator) present
  in the world. Spectator-only or dead-only presence spawns nothing,
  and proximity is measured only against eligible players. Each spawn
  candidate is additionally checked against the world border
  (`WorldBorder#isInside`). Precedence is now documented everywhere as:
  server/world spawn restrictions > zone SLIME block > chunk OFF >
  chunk ON > vanilla.
- **R05 spawn-point safety** — Done. Group members no longer share one
  coordinate: each member rolls its size first, then gets its own
  dispersed candidate validated for that size
  (`SpawnRules.slimeFits` / `footprintRadius` / `clearanceHeight`).
  Size 2/4 slimes require a clear 3x3 footprint with solid non-liquid
  floor under every footprint column and size-aware clearance height
  (size 1: 2, size 2: 3, size 4: 4 blocks), so a large slime cannot be
  placed overlapping a side wall. The footprint stays inside the chunk
  (centre column inset by the radius), so neighbouring chunks are
  never touched. The Y search is bounded by
  `SpawnRules.spawnYRange(worldMinHeight, worldMaxHeight, size)`: the
  whole body stays below Y=40 and inside the world height range. Zone
  block, biome, border and proximity are re-checked per candidate; a
  member whose candidate fails is skipped, not forced.
- **R06 hostile-cap counting** — Done. Hostiles are counted with
  `instanceof Enemy` (`SpawnRules.countsAsHostile`); Paper 1.21.1
  slimes implement Enemy but not Monster, so rc.1 missed them. A group
  is truncated by `SpawnRules.groupSpawnAllowance` so it can never
  exceed either the slime cap or the hostile cap, both caps are
  re-checked before every single spawn, and only successful spawns
  consume cap slots.
- **R07 engine load bound** — Done. One pass examines at most
  `slime-chunk-engine.max-chunks-per-pass` ON chunks (new config,
  default 16, range 1–256, warn+default fallback), rotating through the
  sorted ON list across passes (`SpawnRules.chunkWindow`) so no chunk
  starves and registering many chunks cannot spike a single pass.
  Worlds failing the R04 gate are excluded for the whole pass before
  any chunk work. Chunks are skipped unless loaded **and**
  `chunk.isEntitiesLoaded()`; `getEntities()` is never called on a
  chunk whose entities are not loaded, and chunks/entities are never
  force-loaded.
- **R08 schema-3 required sections** — Done. A schema-3 file missing
  `zones` or `slime-chunk-overrides` is now rejected as corrupt
  (previously `schema-version: 3` alone loaded as empty data, which
  would have skipped the R01 reload write-protection). The valid empty
  form remains `zones: {}` + `slime-chunk-overrides: []`; empty legacy
  files and schema-2 files with a zones section still load. A
  schema-2 file containing only the version line is likewise rejected.
  Chunk coordinates share one range bound
  (`SlimeChunkOverride.MAX_CHUNK_COORD` = 1,875,000) enforced both at
  command registration and on load. Note: this tightens the rc.1 load
  bound by one chunk at the extreme edge (rc.1 accepted ±1,875,001 on
  load); such a file would now be rejected as corrupt rather than
  loaded.

## Accompanying items

- **N13 (optional, done)**: the ON engine was extracted from the
  1,064-line plugin class into `SlimeChunkEngine`; decision logic lives
  in `SpawnRules` as pure functions for unit testing.
- **README**: NATURAL-only filtering is now explicit, including that
  raids and pillager patrols are not stopped by blocking `PILLAGER`;
  chunk OFF covers swamp surface spawns; chunk ON is plugin spawn
  attempts, not a rewrite of vanilla seed determination; precedence,
  engine gates, caps, `max-chunks-per-pass`, schema-3 corruption
  handling, and the R03 binding distinction (below) are documented.
- **Engine-disabled display (T48)**: `/msf check` and
  `/msf chunk info` append an explicit note when the chunk has an ON
  override but `slime-chunk-engine.enabled` is false. The display path
  itself needs a player and is not yet exercised in-game (see below);
  the disabled-engine no-spawn behaviour is smoke-verified.
- **R03 caveat, stated precisely**: a zone with a *saved* world UUID is
  never re-bound to a different same-name world (re-binding
  prevention). A legacy zone with *no* UUID yet binds to the same-name
  world loaded at first binding; if the world was recreated under the
  same name before that first binding, it binds to the new world. This
  is inherent to name-only legacy data and is now documented as such.
- Version raised to 0.1.0-rc.2 (pom.xml, plugin.yml via filtering, jar
  name, README install line, PUBLISH-CHECKLIST).

## Verification

Build/test/smoke in the workshop (`lakuna-linux`,
`~/projects/mobspawnfilter`): OpenJDK 25.0.5.1 + Maven 3.9.12,
`maven.compiler.release=21`. **Smoke servers ran on OpenJDK 21**
(`/usr/lib/jvm/java-21-openjdk-amd64`). Deliverables mirrored to the
Muse VM (`~/workspace/projects/mobspawnfilter/`), jar SHA256 identical.

- `mvn package` success. JUnit: **59 run, 0 failures, 0 errors,
  0 skipped** (SpawnRulesTest 15, ZoneStoreTest 28, ZoneManagerTest 6,
  ZoneTest 10), i.e. the rc.1 48 plus 11 new: R04/T42 world gate +
  spectator/dead eligibility, R05/T43 size-aware footprint + Y range,
  R06/T44 Enemy classification (incl. Slime-implements-Enemy /
  not-Monster assertions) + group allowance against both caps,
  R07/T45–T46 rotating window bound/fairness (1,000 chunks, limit 16,
  full coverage, wrap, stale cursor), R08 chunk-coordinate range,
  schema-3 missing-section rejection, override coordinate range on
  load, and T47 reload write-protection on a truncated schema-3 file.
  No test was skipped in this run (the permission-based save-failure
  test ran as a non-root user).
- Jar: `MobSpawnFilter-0.1.0-rc.2.jar`, 77,885 bytes,
  SHA256 `b4237423a1af629bbf52323f9c01e754c1f15cefdfd16f00d4e820cecbf07bdf`,
  identical in workshop and on the VM.
- Smoke with the **final jar** on isolated Paper 1.21.1 temp servers,
  Java 21, production/existing servers untouched: **47/47 harness
  checks PASS** across six scenarios:
  - **A, WorldEdit 7.3.9 + legacy zones.yml**: migrated to schema 3,
    UUID bound+persisted; list/mob list/add, non-mob rejection, chunk
    list, console chunk-on/create refused; then zones.yml truncated to
    `schema-version: 3` only — reload failed, writes suspended (mob
    add refused), list kept working, truncated file byte-identical;
    file restored, reload re-enabled writes, mob add succeeded; clean
    shutdown.
  - **B, no WorldEdit + schema-2 file**: pos1/pos2 fallback, info,
    reload, schema-3 migration on disk; clean shutdown.
  - **C, corrupt zones.yml at startup**: severe log + plugin disabled,
    file byte-identical; clean shutdown.
  - **E, schema-3-only zones.yml at startup (R08)**: severe log +
    plugin disabled, file byte-identical; clean shutdown.
  - **D, ON override + fast engine config, no player**: override
    loaded/listed, engine-enabled log, after several seconds at
    probability 1.0 no slimes and no engine errors; clean shutdown.
    Verifies only the no-player path, not actual ON spawning.
  - **F, engine disabled in config + ON override**: engine-disabled
    log, override still listed, no slimes; clean shutdown.

## T01–T48 status

Unchanged from rc.1 unless noted. Player-path items remain unverified:
no real client or bot test was run for rc.2.

| ID | Status | Note |
|---|---|---|
| T01 natural spawn before registering | needs player | not exercised |
| T02 suppression after registering | needs player | handler logic automated (SpawnRules) |
| T03 spawn outside zone | needs player | |
| T04 spawn resumes after remove | needs player | remove itself smoke-verified |
| T05 corrupt YAML reload keeps state/file | smoke + automated | scenario A incl. R08 truncation |
| T06 save failure rollback | automated | incl. mob add/remove + override candidates |
| T07 non-admin commands/tab rejected | needs player | checks implemented |
| T08 WE wand create/redefine | needs player | |
| T09 WE incomplete/non-cuboid | needs player | classification implemented |
| T10 pos1/pos2 create without WE | needs player | boot fallback smoke-verified |
| T11 cross-world/stale selection | needs player | guards implemented; reconcile automated |
| T12 boundary/negative/Y judgement | automated | contains/bounds tests |
| T13 other world / same-name recreated | automated | reconcile tests; first-binding caveat documented |
| T14 spawner/egg/summon/split untouched | automated (decision) + needs player | SpawnRules reason table |
| T15 other mobs/existing/oozing untouched | automated (decision) + needs player | per-zone lists tested |
| T16 swamp natural spawn suppression | needs player | OFF scope documented |
| T17 zone identical after restart | smoke (partial) | legacy/schema-2 load+migrate+reload verified |
| T18 check/list/info/duplicate/tab | smoke (partial) | list/info/mob smoke; check/tab need player |
| T19 show outline + huge-zone cap | needs player | caps in code |
| T20 show spam task count | needs player | one-task-per-player in code |
| T21 invalid/data particle fallback | automated (predicate) | |
| T22 quit/world-change task end | needs player | handlers in code |
| T23 YAML missing/type/duplicate rejection | automated | incl. blocked-mobs + schema-3 sections |
| T24 extreme coordinates/volume overflow | automated | incl. chunk-coord range |
| T25 Java 21 runtime | smoke | all smoke servers on OpenJDK 21 |
| T26 final-jar regression | smoke | 47/47 with final jar |
| T27 single zone, multiple mobs suppressed | automated (logic) + needs player | |
| T28 non-listed mob untouched | automated (logic) + needs player | |
| T29 per-zone list separation | automated | |
| T30 overlapping-zone judgement | automated (logic) + needs player | any-blocks |
| T31 mob add/remove + persistence | smoke + automated | console mob add/remove in A |
| T32 invalid mob name/config rejection | smoke + automated | ARMOR_STAND rejected in A; engine config fallback automated |
| T33 legacy SlimeFreeZone migration | smoke + automated | scenario A |
| T34 save-failure mob-list rollback | automated | ZoneManagerTest |
| T35 mob tab completion / permission | needs player | implemented |
| T36 chunk OFF suppression | automated (logic) + needs player | |
| T37 chunk ON spawning (emulation) | needs player | no-player no-spawn smoke only (D) |
| T38 precedence incl. world restrictions | automated (logic) + needs player | SpawnRulesTest gate + precedence |
| T39 bulk selection chunk ops + cap | automated (enumeration) + needs player | cap 256 |
| T40 override persistence/migration | smoke + automated | D load/list; schema-2/legacy in A/B |
| T41 engine caps/performance | automated (pure logic) + smoke (no-player) | in-game load needs player |
| T42 world-wide spawn prohibition respected | automated (gate logic) | doMobSpawning/allowMonsters/limit/spectator; in-game needs player |
| T43 slime size collision judgement | automated (footprint logic) | side wall/floor/ceiling per size; in-game needs player |
| T44 both caps respected | automated | Enemy counting + group allowance |
| T45 unloaded chunk/entity non-interference | code + automated (window) | isEntitiesLoaded guard; not directly observed in smoke |
| T46 many ON chunks load bound | automated | window ≤ limit, rotation covers all |
| T47 schema-3 missing sections rejected + write protection | automated + smoke | ZoneStore/ZoneManager tests, scenarios A/E |
| T48 engine-disabled display + no spawn | smoke (no-spawn/log) + needs player (display) | check/chunk info note implemented, unexercised |

## Still unverified / before publishing

- All player paths above, especially natural-spawn comparison
  (T01–T04, T27–T30), chunk ON actual spawning and OFF suppression
  in-game (T36/T37), WE selection create and bulk chunk ops, and the
  T48 engine-disabled display in `/msf check` / `chunk info`.
- R04 gate behaviour observed in-game (doMobSpawning off with a player
  present, spectator-only presence) — logic is unit-tested, the live
  path is not.
- FAWE, Paper 26.3, Folia, Spigot/Purpur — not claimed, not supported.
- Name availability at publish time (checked 2026-12-16).
- ChatGPT re-review of rc.2 and publish decision; icon. See
  PUBLISH-CHECKLIST.md.
