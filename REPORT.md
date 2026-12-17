# MobSpawnFilter v0.1.0-rc.3 — R09/R10 fixes + player-path (bot) test report

Date: 2026-12-17 (JST). Release candidate only: **not published,
production/Kingdom untouched.** Source is pushed to the **private**
repository Lakuna-2901/MobSpawnFilter (rc.2 commit
`e0b1b278e282d1407aac7abe5b48e12c649a4499`; rc.3 commit in the push
that carries this report). The jar is not in the repository.
SlimeFreeZone rc.1 artifacts are preserved untouched as the slime-only
prototype.

Background: ChatGPT re-reviewed rc.2 on 2026-12-17: PARTIAL (publish
held), R05/R06/R08 PASS, R04/R07 PARTIAL with residual must-fix R09
(world-specific spawn restrictions) and R10 (load outside the rotating
window), rc.3 transition and isolated bot testing approved.
RappiDappi has delegated development approval ("承認俺に振らなくて
勝手にやっていいよ"); general publication and production contact
remain separate decisions.

## R09/R10 status

- **R09 world-specific spawn restrictions** — Done. The engine gate
  now reads the per-world values first:
  `world.getSpawnLimit(SpawnCategory.MONSTER)` and
  `world.getTicksPerSpawns(SpawnCategory.MONSTER)`, falling back to
  the server-wide settings only when the world value is negative (no
  world override). An explicit world value of zero is honoured, not
  overridden by a permissive server setting
  (`SpawnRules.effectiveSpawnLimit` / `effectiveTicksPerSpawns`).
  A zero effective monster spawn limit **or** a zero effective monster
  spawn interval (`ticks-per monster-spawns`) stops engine spawns.
  This remains a gate, not a vanilla mob-cap reproduction. Verified
  live in the bot test (phases 3/4 below): per-world
  `spawn-limits.monster: 0` and per-world `ticks-per-spawn.monster: 0`
  in `world/paper-world.yml` each stopped ON-chunk spawning while the
  server-wide settings stayed at their defaults, and removing the
  overrides restored spawning (phase 5).
- **R10 load outside the rotating window** — Done. The sorted ON-chunk
  list is cached in the engine (`SpawnRules.onChunksSorted`) and
  rebuilt only when the override state actually changes: after every
  successful commit (`MobSpawnFilterPlugin.commitState`), on
  successful reload and at engine start (`SlimeChunkEngine.start` →
  `refreshOnChunks`). A failed reload keeps the previous live state,
  so the cache stays correct without a rebuild. A pass no longer scans
  or re-sorts all overrides. The per-pass world-gate cache now stores
  `Optional<WorldGate>`, so a rejected world is cached as rejected for
  the whole pass instead of being recomputed per chunk (the rc.2
  `computeIfAbsent` returning null stored nothing).
- **Minor items** — Spawn success now requires `spawned.isValid()` in
  addition to non-null, so a cancelled/invalid entity does not consume
  cap slots. Group-member position duplication was observed in the bot
  test: members receive separate candidates (unit-tested in rc.2) but
  can still land on the same/adjacent columns by chance, and slimes
  hop, so exact spawn coordinates are not distinguishable after the
  fact; no same-coordinate stacking defect was observed. The one weak
  smoke check from rc.2 ("A no severe errors", which contained
  `or True` and could not fail) was replaced with a real assertion:
  every SEVERE line in scenario A must be the expected reload-failure
  line and no `Exception` may appear. It passes (see Verification);
  its scope is scenario A's log only.
- Version raised to 0.1.0-rc.3 (pom.xml, plugin.yml via filtering, jar
  name, README install line and world-restriction description,
  PUBLISH-CHECKLIST).

## Verification

Build/test/smoke/bot in the workshop (`lakuna-linux`,
`~/projects/mobspawnfilter`): OpenJDK 25.0.5.1 + Maven 3.9.12,
`maven.compiler.release=21`. **Smoke and bot servers ran on OpenJDK
21** (`/usr/lib/jvm/java-21-openjdk-amd64`), isolated Paper 1.21.1,
production/existing servers untouched. Deliverables mirrored to the
Muse VM (`~/workspace/projects/mobspawnfilter/`), jar SHA256
identical.

- `mvn package` success. JUnit: **61 run, 0 failures, 0 errors,
  0 skipped** (SpawnRulesTest 17, ZoneStoreTest 28, ZoneManagerTest 6,
  ZoneTest 10), i.e. the rc.2 59 plus 2 new: R09 world-over-server
  limit/interval resolution (explicit world zero wins, negative world
  value falls back, gate end-to-end) and R10 ON-list construction
  (OFF excluded, stable world/X/Z order, immutable). The rc.2 gate
  test was updated for the new interval parameter.
- Jar: `MobSpawnFilter-0.1.0-rc.3.jar`, 78,872 bytes,
  SHA256 `b79a15cea90eeed02a29cc8a97b351baca8bd0aa956f515964b6199bacb35c4d`,
  identical in workshop and on the VM. This is the exact jar used in
  the smoke and bot tests below.
- Smoke with the **final jar**: **47/47 harness checks PASS**, same six
  scenarios as rc.2 (A WorldEdit + legacy migration + R08 reload
  write-protection, B no-WorldEdit schema-2 migration, C corrupt
  startup disables, E schema-3-only startup disables, D ON override
  no-player no-spawn, F engine-disabled no-spawn), with the weak
  check replaced as described above.

## Player-path (bot) test

Mineflayer bots (op `MsfBot`, non-op `MsfGuest`) on an isolated flat
Paper 1.21.1 world (seed 12345, surface Y=-60, view/simulation
distance 6), WorldEdit 7.3.9 present, engine interval 20 ticks,
attempt probability 1.0, caps 8 slimes / 32 hostiles per chunk.
Natural slime spawns from neighbouring vanilla slime chunks were
fenced off with guard zones blocking SLIME everywhere except the ON
chunk column, so ON/OFF observations are not contaminated. Counts
below are distinct entity IDs observed by the bot in the stated
window and include slime split children where noted; they are
observations, not spawn-event counts. Harness total: **53/56 checks
PASS**; the 3 failures are analysed below the table and none is a P0
failure.

### P0 results

| Item | Result | Observation |
|---|---|---|
| Natural spawns before zone (T01) | PASS | Night, hard: 161 hostile IDs observed (mostly slimes incl. splits, plus other hostiles) |
| Natural spawns inside zone suppressed (T02) | PASS | 209x209 zone blocking 12 mob types; 0 hostiles in 60 s |
| Natural spawns resume after zone remove (T04) | PASS | 73 hostile IDs incl. zombies |
| Chunk ON spawns slimes in a non-slime chunk (T37) | PASS | Chunk 4,0 verified vanilla-no via `/msf check`; slimes observed inside that chunk (x 65–76, z 1–14) |
| Zone block beats chunk ON (precedence) | PASS | SLIME zone over the ON chunk: 0 slimes in 20 s; removing it resumed spawning |
| doMobSpawning off gates engine (R04/T42 live) | PASS | 0 slimes in 20 s with gamerule off; resumed when turned back on |
| Chunk OFF / AUTO in non-slime chunk | PASS | 0 slimes in 20 s (OFF) and 15 s (AUTO); ON again resumed spawning (also exercises the R10 cache refresh on commit) |
| World monster spawn limit 0 gates engine (R09 live) | PASS | Restart with per-world `spawn-limits.monster: 0`: 0 slimes in 20 s |
| World ticks-per-spawn 0 gates engine (R09 live) | PASS | Restart with per-world `ticks-per-spawn.monster: 0`: 0 slimes in 20 s |

"Player absent → no spawns" remains covered by smoke scenario D;
"appropriate environment → spawns" is the T37 row above. The two are
evaluated separately, as requested.

### P1 results

| Item | Result | Observation |
|---|---|---|
| WorldEdit selection create (T08) | PASS | `//pos1`/`//pos2` + `/msf create` with 12 mob types; info display correct |
| Show command (T19, partial) | PASS (weak) | `/msf show` accepted, "Showing zone … for 5s"; particles themselves are not observable by the bot |
| Summon untouched inside blocking zone (T14) | PASS | `/summon` slime inside SLIME zone existed |
| check / chunk info display | PASS | override ON, effective yes, vanilla no shown correctly |
| Engine-disabled display + no spawn (T48) | PASS | Restart with engine disabled: check shows the disabled note, 0 slimes in 20 s |
| Persistence across restarts (T17/T40) | PASS | Zone and ON override listed after each of 4 restarts; spawning recovered after overrides removed |
| Non-admin command rejection (T07) | PASS (behaviour) | Guest got "Unknown or incomplete command" (command hidden by plugin.yml permission) and no tab-completion subcommands; the harness expected a permission message, so its assertion failed — see below |
| Slime cap as hard in-chunk population cap (T41) | FAIL (observation) | In-chunk slime count reached 20 against `max-slimes-per-chunk: 8` — see below |
| pos1/pos2 fallback create (T10) | not run | Boot fallback is smoke-verified (scenario B); bot create without WorldEdit was not exercised |
| Bulk chunk ops / cap (T39), size-specific placement in-game (T43), engine load timing (T41/T46) | not run | Logic is unit-tested; no in-game measurement was made |

### The 3 harness failures

1. `P1-slime-cap-in-chunk` — real observation, not a harness bug.
   The cap gates spawn *attempts* by the count inside the chunk at
   pass time (R06, unit-tested: a group never pushes either count
   past its cap at spawn moment). It is not a hard population cap:
   slimes hop out of the chunk, more spawn, and they hop back in, so
   the in-chunk population reached 20 with a cap of 8 under
   probability 1.0 / 20-tick interval. Whether the cap should also
   bound the standing population is a spec question for re-review;
   the README describes it as a per-chunk cap on engine spawns.
2. `P1-nonadmin-command-rejected` — harness assertion mismatch. The
   guest was rejected (command not visible without permission), just
   with Bukkit's unknown-command message instead of the plugin's
   permission message. Behaviour is correct; the test expectation was
   wrong.
3. `bot phase1 exit` — consequence of 1 and 2 (exit code), not an
   additional failure.

Mineflayer also printed a non-fatal `PartialReadError` while parsing
registry data on join; it did not affect commands, chat or entity
observation.

## T01–T48 status (changes from rc.2)

| ID | Status | Note |
|---|---|---|
| T01/T02/T04 natural spawn before/inside/after zone | bot PASS | see P0 table |
| T03 spawn outside zone | bot (partial) | guard zones + ON column show outside-zone spawning; no dedicated boundary walk |
| T07 non-admin commands/tab rejected | bot PASS | unknown-command rejection + empty tab completion |
| T08 WE selection create | bot PASS | `//pos1`/`//pos2` path; wand item itself not used |
| T14 summon untouched | bot PASS | spawner/egg/split still automated-only |
| T17/T40 persistence after restart | bot PASS | 4 restarts |
| T18 check/list/info | bot PASS | tab completion for admin not exercised |
| T19 show outline | bot weak PASS | command accepted; particles unobserved |
| T36 chunk OFF suppression | bot PASS | in a non-slime chunk; swamp-surface OFF (T16) still untested |
| T37 chunk ON spawning | bot PASS | in-chunk observation, guard-zone fenced |
| T38 precedence incl. world restrictions | bot PASS | zone > ON, doMobSpawning, world limit/interval (R09) |
| T42 world-wide spawn prohibition | bot PASS | gamerule + per-world limit/interval; spectator-only still logic-only |
| T48 engine-disabled display + no spawn | bot PASS | note shown in `/msf check` |
| T10 pos1/pos2 create, T39 bulk ops, T41/T43/T45/T46 in-game | not run | automated/smoke coverage as in rc.2 |

All other T-items keep their rc.2 status.

## Still unverified / before publishing

- Real-client (human) confirmation; bot observation cannot see
  particles (show outline), tab-completion rendering for admins, or
  wand interaction.
- Swamp surface slime suppression by chunk OFF (T16), spectator-only
  presence in-game, bulk chunk selection in-game, pos1/pos2 bot
  create, engine pass timing under many ON chunks.
- The standing-population cap question above.
- FAWE, Paper 26.3, Folia, Spigot/Purpur — not claimed, not supported.
- Name availability at publish time (checked 2026-12-16).
- ChatGPT re-review of rc.3 and publish decision; icon. See
  PUBLISH-CHECKLIST.md.
