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

## Final release verification F01–F10 (2026-12-17)

ChatGPT re-reviewed rc.3 as implementation PASS / overall PARTIAL and
approved moving to final release verification: R01–R10 CLOSED, feature
freeze, no rc.4 requested. The checks below ran on the isolated Paper
1.21.1 / Java 21 workshop servers with Mineflayer bots (op `MsfBot`,
non-op `MsfGuest`, extra bots where noted), flat world seed 12345,
WorldEdit 7.3.9 unless stated. The jar under test was the rc.3 jar
(SHA256 `b79a15cea90eeed02a29cc8a97b351baca8bd0aa956f515964b6199bacb35c4d`);
the only later change is documentation (README/config.yml cap
wording, F10 — config.yml comments only, no code or config-value
change), after which the jar was rebuilt (79,040 bytes, SHA256
`685a916f2bf802ae0b83293e3a829b603db7cfb8a73c2cff2c5814659ae8537a`,
still version 0.1.0-rc.3) and regression re-run on the rebuilt jar
(see F10). Counts are distinct entity IDs
observed by a bot in the stated window unless simultaneous counts are
given; cumulative IDs and simultaneous population are reported
separately where the distinction matters (F01). General publication,
distribution-site listing and production contact remain out of scope.

| ID | Result | Method / observation |
|---|---|---|
| F01 T41 cap gate log | PASS | Enclosed non-slime chunk (4,0) set ON, engine interval 20t, probability 1.0, sampled every 0.5 s. Slime cap 2: pre-spawn count 0, first batch 1–2 (allowance 2), reached simultaneous 2; 30 s at cap: simultaneous max 2, **no new ID while previous sample was at cap** (cumulative window 2–3, the extra ID followed a despawn below cap). After teleporting the standing slimes away the gate reopened and refilled to 2. Hostile cap 3 (slime cap 8, restart): pre 0, first batch 3 (allowance 3), simultaneous max 3 over 30 s at cap, no new ID while at cap (cumulative 6 across despawn/refill cycles). The cap is therefore verified as a spawn gate on additional engine spawns, not a standing-population limit. |
| F02 zones inside/outside/overlap/mob-specific | PASS | Night, hard. Zone A x[-64,-1] blocks ZOMBIE, zone B x[-32,31] blocks SKELETON (overlap x[-32,-1]). First-seen positions (250 ms sampling, 3-block boundary margin): 0 zombies first seen inside A, 0 skeletons inside B; zombies first seen outside A (4–19), skeletons outside B (7–16), and unblocked creepers first seen inside the overlap (1–2). Two runs (58 and 26 first-seen hostiles). |
| F03 real slime chunk OFF/AUTO | PASS | Vanilla slime chunk (-5,2) verified by `/msf check`, enclosed with glass walls/roof so hop-ins cannot contaminate. AUTO: natural slimes appeared inside (first at ~62 s, cumulative 2 in 150 s). Chunk OFF: box verified empty, then 0 slimes in 60 s. Back to AUTO: slimes resumed (cumulative 1 in 150 s). This is a direct suppression proof for vanilla slime-chunk spawns, with the caveat that the vanilla rate here was slow (~1 per minute), so the 60 s OFF window alone would be weak; the before/after contrast carries it. |
| F03 swamp surface OFF/AUTO | NOT VERIFIED | No swamp-surface slime spawn was observed despite repeated attempts (below), so OFF suppression in a swamp has no baseline and is not claimed. The OFF code path itself is the same NATURAL-spawn cancellation verified directly on the vanilla slime chunk above. |
| F04 pos1/pos2 without WorldEdit | PASS | Separate server with no WorldEdit jar: `/msf pos1`/`pos2` set corners, `/msf create fallbackzone SLIME CREEPER` created from pos1/pos2 corners, info/mob add/remove and current-chunk `/msf chunk on` all worked. |
| F05 WE bulk chunk ops + 256 limit | PASS | WE selection covering 257 chunks: refused with "Selection covers more than 256 chunks; refusing… No change was made" and override count unchanged. Exactly 256 chunks (16x16): applied ("256 chunk(s)"), override count baseline+256; bulk `auto` on the same selection cleared back to baseline. |
| F06 spectator-only | PASS | ON chunk enclosed, cap 2. Bot switched to spectator (only player), box cleared and verified empty: 0 slimes in 25 s of engine passes. Back to creative: spawning resumed (cumulative 3). An earlier attempt sampled pre-existing slimes that had refilled between clearing and switching; the re-run switches first, then clears. |
| F07 show outline | PASS (indirect) | `/msf show showzone` accepted ("Showing zone 'showzone' for 5s"); immediate re-show accepted (code cancels the previous per-player task before starting a new one, so at most one show task per player); unknown zone and removed zone both error with "No zone named …"; show works again after the 5 s duration expires. Particles themselves are not observable by a bot, so boundary drawing quality and exact end-of-draw remain **not visually verified**; evidence is command acceptance, error paths, expiry/re-show behaviour and no server errors. |
| F08 many ON chunks load | PASS | 441 ON chunks registered around origin (two WE bulk ops, 252+189), view/simulation distance 10, engine interval 20t, probability 1.0, Paper `mspt` sampled 6x per configuration with a bot present. Average 5 s MSPT: engine disabled ~3.7 ms, `max-chunks-per-pass: 16` ~6.1 ms, `max-chunks-per-pass: 256` ~12.2 ms; TPS 20.0 in all three. Visible slimes at sample end were 76 / 446 / 885 respectively, so the figures include entity ticking of the accumulated slimes, not engine pass cost alone; they do show the per-pass bound roughly halving tick time versus examining 256 chunks per pass under identical registration. |
| F09 non-NATURAL paths | PASS | Inside a zone blocking SLIME/COW/ZOMBIE: `/summon` slime existed; size-4 slime killed in-zone split into 3 children; slime spawn egg dispensed in-zone produced a slime; two cows fed wheat in-zone produced a calf (2 -> 3 cows). Zombie spawner in-zone produced no zombie in 30 s in daylight (spawner light rules), and produced a zombie at night on re-test. |
| F10 docs + harness expectation + regression | PASS | README (EN+JA) and config.yml now state the caps limit the engine's additional spawns and that movement/splitting/other routes can exceed the configured value. Bot harness guest expectation corrected: non-admin `/msf list` must yield "Unknown or incomplete command" with zone state unchanged, and the same command from an admin must succeed — verified live (guest unknown-command, no tab subcommands, admin list OK, zone count unchanged). The original rc.3 harness record (53/56, expectation mismatch) is kept above; this is the re-test. Final regression after the documentation-only change and jar rebuild: JUnit **61 run, 0 failures, 0 errors, 0 skipped** (SpawnRulesTest 17, ZoneStoreTest 28, ZoneManagerTest 6, ZoneTest 10) and isolated Paper 1.21.1 / Java 21 smoke **47/47 PASS** on the rebuilt jar. |

Swamp attempts (all full-moon midnight, hard, swamp biome confirmed
server-side with `execute if biome` and client biome id 53, platform
at Y=60, guard zones cancelling other hostiles and underground
slimes): 240 s with 1 bot observing an enclosed chunk; 300 s with
4 bots observing two enclosed chunks; 360 s with 9 bots observing a
128x112 swamp platform-wide first-seen positions with chunk (10,0)
OFF as the comparative arm and the monster spawn limit raised to
1000 on the test server; and a repeat of the comparative run after
fixing guard-zone Y bounds (coordinate-specified WE positions). Every
run observed **zero** swamp-surface slimes in both OFF and AUTO areas.
A debug run with guards removed showed natural spawns working around
the platform (600+ hostiles accumulated underground, saturating the
cap), so the setup was not spawn-dead in general; the swamp slime
rate under these conditions was simply too low to obtain a baseline
in the time spent. Earlier attempts that never set the biome
(unloaded chunks / fillbiome volume limit) are excluded from this
account. Swamp OFF therefore remains unverified by direct observation.

### Harness failures during F-verification (kept for the record)

First full run scored 85/100 harness checks; every failure was
analysed and re-run rather than waived: F01 hostile-cap and F06
samples were contaminated by split children / engine refill between
clearing and sampling (fixed by gating spawns off while clearing);
the F02 zombie assertion initially lacked the zone's west bound (raw
first-seen data re-evaluated clean, then re-run PASS); the first swamp
attempts never set the biome (`fillbiome` on unloaded chunks, then
over the 32768-block volume limit) and are not counted as evidence;
the spawner check needed night (above); the `mspt` parser did not
match Paper's output format, so F08 figures were read from the raw
console lines. Re-runs: F01/F02/F06 suite 35/35 PASS.

### Still unverified after F01–F10

- Swamp-surface OFF suppression by direct observation (above).
- Real-client visual confirmation: show particles/boundary drawing,
  wand interaction, admin tab-completion rendering.
- FAWE, Paper 26.3, Folia, Spigot/Purpur — not claimed, not supported.
- Name availability at publish time (last checked 2026-12-16); icon.
- ChatGPT review of this F01–F10 verification and the publish decision.

## v0.1.0 release preparation (2026-12-17)

ChatGPT final review of F01–F10: overall PASS, technical approval for
v0.1.0 publication (2026-12-17). Release preparation done the same
day; general publication and distribution-site listing were **not**
performed — the repository remains private.

Changes from rc.3 (commit `55935ed332528c7e18b076ac58039b8e5bac8b2c`):
version strings and documentation only, no Java source or
config-value changes.

- `pom.xml` version `0.1.0-rc.3` → `0.1.0` (`plugin.yml` follows via
  `${project.version}`; verified inside the jar).
- README: install jar name `MobSpawnFilter-0.1.0.jar`, supported
  environment wording (Paper 1.21.1 / Java 21 verified, WorldEdit
  7.3.9 optional and verified with/without, Paper 26.3 / FAWE /
  Spigot / Purpur unverified, Folia not supported), new "Known
  unverified items" section (swamp-surface OFF suppression,
  real-client visual confirmation) and a no-performance-guarantee
  note.
- LICENSE header product name updated SlimeFreeZone → MobSpawnFilter;
  copyright (C) 2026 Lakuna, GPL-3.0-or-later full text unchanged.
  Corresponding source is this repository; WorldEdit is a separate
  `provided` dependency, not bundled.
- `RELEASE-NOTES.md` added (feature summary, supported environment,
  unverified items, rc.1–rc.3 history).
- `PUBLISH-CHECKLIST.md` finalized: remaining items are only the
  icon and the publication operations themselves.

Final artifact and regression:

- `MobSpawnFilter-0.1.0.jar`, 79,024 bytes,
  SHA256 `7f5ed79026912369d5493b811b824d5c13561f65fd83037d99452f4e0872369b`
  (workshop and VM mirror identical).
- JUnit on the release build: **61 run, 0 failures, 0 errors,
  0 skipped** (SpawnRulesTest 17, ZoneStoreTest 28, ZoneManagerTest 6,
  ZoneTest 10).
- Java 21 isolated Paper 1.21.1 smoke on the final jar, with and
  without WorldEdit 7.3.9: clean boot, plugin enabled as v0.1.0,
  `/msf help`, `/msf list`, `/msf chunk list`, `/msf reload` all
  answered, no SEVERE, no Exception, clean shutdown (16/16 checks).
  This is a basic regression on top of the rc.3/F01–F10 evidence, not
  a repeat of the full bot suite.

Name re-check, 2026-12-17 21:03 JST, registry APIs:

- Modrinth (api.modrinth.com v2): search `MobSpawnFilter` 0 hits;
  project slugs `mob-spawn-filter` and `mobspawnfilter` both 404.
- Hangar (hangar.papermc.io api/v1): project `MobSpawnFilter` 404;
  search count 0.
- SpigotMC via Spiget (api.spiget.org v2): resource search empty
  (404).
- GitHub repository name search: only our own
  Lakuna-2901/MobSpawnFilter.

No same-name project was found outside our own repository. This is a
point-in-time registry check, not a guarantee; re-verify when
creating listings.
