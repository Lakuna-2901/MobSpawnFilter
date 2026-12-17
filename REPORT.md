# MobSpawnFilter v0.1.0-rc.1 — generalization + review-fix report

Date: 2026-12-16 (JST). Release candidate only: **not published, not
pushed anywhere, production/Kingdom untouched.** SlimeFreeZone rc.1
artifacts are preserved untouched as the slime-only prototype.

Background: ChatGPT (チャッピー) re-reviewed SlimeFreeZone rc.1 as
PARTIAL (publish held) with must-fix R01–R03, and relayed a spec change
to generalize from slime-only to per-zone blocked mobs with a rename.
RappiDappi confirmed in his own words: 「MobSpawnFilterで一般化して」.
Additionally, RappiDappi directly added a slime-chunk ON/OFF override
spec (「スライムだけチャンクも変えれるように」→「チャンクON/OFF両方
できるようにして」); this is a user-added spec beyond the review's
feature freeze, confirmed by the user directly.

## R01–R03 status

- **R01 reload-failure write protection** — Done. `ZoneManager` holds
  live state (zones + chunk overrides) and a writes-suspended flag. A
  failed reload keeps live state, leaves the corrupt file untouched,
  and suspends all writes: create/redefine/remove, mob add/remove,
  chunk on/off/auto, and WorldLoadEvent auto-UUID-binding saves are
  refused with a clear message. Spawn suppression with existing
  zones/overrides continues; read-only commands (list/info/check/mob
  list/chunk list/help/show) keep working. A successful reload clears
  the suspension. Startup-corrupt still logs severe and disables.
- **R02 non-atomic replace safety** — Done. Saves write a temp file and
  move with `ATOMIC_MOVE` only; `AtomicMoveNotSupportedException`
  propagates as a save failure (no plain-replace fallback), the temp
  file is removed, and the original stays intact. The move step is
  injectable (`ZoneStore.FileMover`) and failure-tested.
- **R03 UUID binding save-failure** — Done. Reconcile computes candidate
  bindings, persists first, and applies to live state only after save
  success. On failure zones stay unbound in memory, so a restart cannot
  bind a legacy zone to a different same-name world. Binding is not
  attempted while writes are suspended (R01).

## Generalization (spec change 5-1..5-7)

- **5-1 Name**: `MobSpawnFilter`, confirmed by RappiDappi. Registry
  check 2026-12-16 by Lakuna: Modrinth search 0 hits / slug
  `mob-spawn-filter` 404, Hangar slug 404, GitHub repo search 0,
  Spiget 404 (search/slug APIs; not a guarantee at publish time).
- **5-2/5-3 Per-zone blocked mobs**: each zone has an
  `EnumSet<EntityType>`; spawn cancelled iff NATURAL + inside zone +
  type in that zone's set. Overlapping zones: any containing zone
  blocking the type cancels. Spawner/egg/summon/split/breeding/
  existing/non-NATURAL untouched. No spawn-reason customization.
- **5-4 Persistence**: `schema-version: 3`, `blocked-mobs` per zone.
  Unknown mob names, wrong types, duplicates (after case
  normalization), and non-mob entities (armor stand, item frame, boat,
  player) are rejected, never silently ignored. Empty list is valid
  (blocks nothing) and distinct from a missing field.
- **5-5 Legacy migration**: SlimeFreeZone files (no schema, no
  blocked-mobs) migrate to blocked={SLIME}, preserving name/UUID/
  coordinates; schema-2 files load and bump to 3 on save. Schema-2+
  files missing `blocked-mobs` are corrupt. Unknown schema rejected.
  Migration persists only via successful atomic save; on save failure
  the migrated in-memory state (without UUID binding) stays live and
  the original file is untouched.
- **5-6 Commands**: `/mobspawnfilter` alias `/msf`;
  help/create/list/info/remove/redefine/show/pos1/pos2/check/reload
  plus `mob add|remove|list <zone> [MOB]`. `create <name> [MOB...]`
  defaults to `{SLIME}`; success message states blocked mobs and
  selection source. Redefine keeps the mob list. Mob add/remove are
  transactional with rollback; removing the last mob warns. Info shows
  blocked mobs; check shows containing zones + slime-chunk status.
  Permission `mobspawnfilter.admin` (default op), explicit checks in
  onCommand and onTabComplete (subcommands, zone names, mob names).
- **5-7 Performance**: per-world zone index, early exit for
  non-NATURAL / no zones in world, EnumSet membership, no block
  expansion, no chunk force-loading.

## Slime-chunk override (user-added spec, slime only)

- Per-chunk modes ON / OFF / AUTO (absence), stored by world UUID +
  chunk X/Z in zones.yml schema 3. R01 suspension and R02
  atomic-save/rollback apply to override changes.
- `/msf chunk on|off|auto|info|list`. No WE selection → current chunk;
  complete WE cuboid → all intersecting chunks, cap 256 (refused above
  with a clear message). Incomplete/non-cuboid selection is an error,
  no silent fallback. Console: `list` only; on/off/auto/info are
  player-only (documented in README/help messages).
- `/msf check` shows vanilla slime-chunk yes/no, override mode,
  effective status, and containing zones with their blocked mobs.
- OFF: cancels NATURAL slime spawns in that chunk, in addition to zone
  filtering.
- ON is an **emulation** — vanilla seed-based determination cannot be
  rewritten by a Paper plugin, stated in README/listing/command
  output. Plugin-driven attempts: overworld only, Y<40, any light,
  not Peaceful, loaded chunks only (never force-load), player
  24–128 blocks away, spawnable floor + 3-block headroom,
  mushroom_fields/deep_dark excluded, group up to 4, sizes 1/2/4
  difficulty-skewed (approximation), per-chunk slime/hostile caps
  (approximation, no vanilla mob-cap parity claim), spawn reason
  CUSTOM after explicit zone-block check. Precedence: zone block >
  chunk OFF > chunk ON > vanilla. Vanilla slime chunks are skipped by
  the engine to avoid double spawning. Single repeating task,
  cancelled on disable; config (enabled/interval/probability/caps)
  validated with warn+default fallback.
- Bug found by smoke and fixed: YAML 1.1 parsers read unquoted
  `mode: ON` as boolean true on the server (unit-test classpath parsed
  it as a string). Overrides now persist as `FORCE_ON`/`FORCE_OFF`,
  and loading accepts booleans and ON/OFF/FORCE_* strings.

## License

GPL-3.0-or-later (decided earlier under RappiDappi's delegation;
reviewer closed the question). LICENSE (full GPL-3.0 text, copyright
Lakuna 2026), README and pom.xml carried over with the new name.
WorldEdit remains a separate `provided` dependency, not bundled.

## Verification

Build/test/smoke in the workshop (`lakuna-linux`,
`~/projects/mobspawnfilter`): OpenJDK 25.0.5.1 + Maven 3.9.12,
`maven.compiler.release=21`. **Smoke servers ran on OpenJDK 21.0.13.1**
(T25). Deliverables mirrored to the Muse VM
(`~/workspace/projects/mobspawnfilter/`), jar SHA256 identical.

- `mvn package` success. JUnit: **48 run, 0 failures** (ZoneTest 10,
  ZoneStoreTest 26, ZoneManagerTest 5, SpawnRulesTest 7): prior rc.1
  coverage adapted (corruption, types, duplicates, ranges, volume,
  particle, binding) plus R01 suspension/re-enable, R02
  atomic-unsupported refusal + original intact, R03 binding only after
  save success, multi-mob/per-zone separation/overlap precedence, mob
  validation, empty list, schema-2 missing blocked-mobs, legacy and
  schema-2 migration, unknown schema, blocked-mobs and override
  round-trips, override validation incl. YAML-boolean modes, bulk
  chunk enumeration + cap, proximity/caps/group/size ranges, engine
  environment gate, invalid engine config fallback.
- Jar: `MobSpawnFilter-0.1.0-rc.1.jar`, 69,040 bytes,
  SHA256 `465e4984f7f9589998afa69520f835687c67be12ca2d702f664938700df91825`,
  identical in workshop and on the VM.
- Smoke with the **final jar** (T26) on isolated Paper 1.21.1 temp
  servers, Java 21, production/existing servers untouched:
  **40/40 checks PASS** across four scenarios:
  - **A, WorldEdit 7.3.9 + legacy zones.yml**: migrated to schema 3,
    blocked={SLIME}, UUID bound and persisted; help/list/mob
    list/add/non-mob rejection; chunk list empty; chunk on and create
    refused from console; corrupt reload reported + writes suspended
    (mob add refused, list/chunk list still work, corrupt file
    byte-identical); fix + reload re-enables writes; clean shutdown.
  - **D, ON override + fast engine config, no player**: override
    loaded and listed; after several engine ticks with probability
    1.0, `kill @e[type=minecraft:slime]` found no slimes (no player in
    range → no spawns) and no engine errors; clean shutdown. This
    verifies only the no-player path, not actual ON spawning.
  - **B, no WorldEdit + schema-2 file**: enabled with pos1/pos2
    fallback, migrated to schema 3 keeping blocked mobs, info/reload
    OK, clean shutdown.
  - **C, corrupt zones.yml at startup**: severe log + disabled,
    command answers unknown/incomplete with no stack trace, corrupt
    file byte-identical, clean shutdown.

## T01–T41 status

| ID | Status | Note |
|---|---|---|
| T01 natural spawn before registering | needs player | not exercised |
| T02 suppression after registering | needs player | handler logic automated (SpawnRules) |
| T03 spawn outside zone | needs player | |
| T04 spawn resumes after remove | needs player | remove itself smoke-verified |
| T05 corrupt YAML reload keeps state/file | smoke + automated | scenario A; writes now also suspended (R01) |
| T06 save failure rollback | automated | incl. mob add/remove + override candidates |
| T07 non-admin commands/tab rejected | needs player | checks implemented |
| T08 WE wand create/redefine | needs player | |
| T09 WE incomplete/non-cuboid | needs player | classification implemented |
| T10 pos1/pos2 create without WE | needs player | boot fallback smoke-verified |
| T11 cross-world/stale selection | needs player | guards implemented; reconcile automated |
| T12 boundary/negative/Y judgement | automated | contains/bounds tests |
| T13 other world / same-name recreated | automated | reconcile tests |
| T14 spawner/egg/summon/split untouched | automated (decision) + needs player | SpawnRules reason table |
| T15 other mobs/existing/oozing untouched | automated (decision) + needs player | per-zone lists tested |
| T16 swamp natural spawn suppression | needs player | |
| T17 zone identical after restart | smoke (partial) | legacy/schema-2 load+migrate+reload verified |
| T18 check/list/info/duplicate/tab | smoke (partial) | list/info/mob smoke; check/tab need player |
| T19 show outline + huge-zone cap | needs player | caps in code |
| T20 show spam task count | needs player | one-task-per-player in code |
| T21 invalid/data particle fallback | automated (predicate) | |
| T22 quit/world-change task end | needs player | handlers in code |
| T23 YAML missing/type/duplicate rejection | automated | incl. blocked-mobs validation |
| T24 extreme coordinates/volume overflow | automated | |
| T25 Java 21 runtime | smoke | all smoke servers on OpenJDK 21.0.13.1 |
| T26 final-jar regression | smoke | 40/40 with final jar |
| T27 single zone, multiple mobs suppressed | automated (logic) + needs player | |
| T28 non-listed mob untouched | automated (logic) + needs player | |
| T29 per-zone list separation | automated | |
| T30 overlapping-zone judgement | automated (logic) + needs player | any-blocks |
| T31 mob add/remove + persistence | smoke + automated | console mob add/remove in A |
| T32 invalid mob name/config rejection | smoke + automated | ARMOR_STAND rejected in A |
| T33 legacy SlimeFreeZone migration | smoke + automated | scenario A |
| T34 save-failure mob-list rollback | automated | ZoneManagerTest |
| T35 mob tab completion / permission | needs player | implemented |
| T36 chunk OFF suppression | automated (logic) + needs player | |
| T37 chunk ON spawning (emulation) | needs player | no-player no-spawn smoke only (D) |
| T38 precedence zone > OFF > ON > vanilla | automated (logic) + needs player | SpawnRulesTest |
| T39 bulk selection chunk ops + cap | automated (enumeration) + needs player | cap 256 |
| T40 override persistence/migration | smoke + automated | D load/list; schema-2/legacy in A/B |
| T41 engine caps/performance | automated (pure logic) + smoke (no-player) | in-game load needs player |

## Still unverified / before publishing

- All player paths above, especially natural-spawn comparison
  (T01–T04, T27–T30), chunk ON actual spawning and OFF suppression
  in-game (T36/T37), WE selection create and bulk chunk ops.
- FAWE, Paper 26.3, Folia, Spigot/Purpur — not claimed, not supported.
- Name availability at publish time (checked 2026-12-16, see above).
- ChatGPT re-review and publish decision; GitHub repo under
  Lakuna-2901; icon. See PUBLISH-CHECKLIST.md.
