# MobSpawnFilter

Block natural spawns of chosen mob types inside selected areas on a Paper
server, and override slime chunks per chunk (ON/OFF). One small job, done
with a WorldEdit selection (or built-in corners).

地下拠点がスライムチャンクに被って、明るくしてもスライムが湧き続ける。
村にゾンビやピリジャーが湧くのが邪魔。そんな場所だけを範囲選択して、
指定したMobの自然スポーンを止めるための軽量プラグインです。
スライムチャンク自体も、チャンク単位でON/OFFを上書きできます。

## What it does / できること

- Cancels **natural** spawns of the mob types listed for each zone
  (e.g. underground base: `SLIME, CREEPER`; village: `ZOMBIE, PILLAGER`).
- Only the NATURAL spawn reason is filtered. Spawners, spawn eggs,
  `/summon`, breeding, mob splitting (e.g. slimes splitting when
  killed), and event-driven spawns such as **raids and pillager
  patrols** are **not** affected — blocking `PILLAGER` in a zone does
  not stop a raid from spawning pillagers there.
- Existing mobs are left alone; mobs can still wander in from outside.
- It performs no block protection and no entry restriction.
- Slime-chunk overrides per chunk: `OFF` stops natural slime spawns in
  that chunk — including swamp surface spawns, not just slime-chunk
  spawns below Y=40; `ON` makes the chunk behave like a slime chunk
  (emulated by the plugin's own spawn attempts, see below — it does not
  rewrite the vanilla seed-based determination); `AUTO` removes the
  override.
- Precedence: **server/world spawn restrictions > zone block > chunk
  OFF > chunk ON > vanilla**.

WorldGuard can also block spawns per region (`deny-spawn`, with
`passthrough` if you don't want protection). MobSpawnFilter exists for
servers that only want this behaviour, set up with a few commands and no
region flags to manage.

## Slime-chunk ON is an emulation / ONは再現（エミュレーション）です

A Paper plugin cannot rewrite vanilla's seed-based slime-chunk
determination, and `/msf check` / `chunk info` still report the vanilla
value separately from the override. For `ON` chunks the plugin runs its
own spawn attempts mimicking vanilla slime-chunk rules:

- Overworld only, below Y=40, any light level, not on Peaceful.
- World spawn restrictions win over chunk ON: `doMobSpawning` off,
  monsters disallowed for the world, a zero effective monster spawn
  limit or monster spawn interval (`ticks-per monster-spawns`; the
  per-world setting wins, the server-wide setting is the fallback), or
  only spectator/dead players present all mean no engine spawns.
  Spawns never land outside the world border.
- Loaded chunks only; chunks and their entities are never force-loaded.
  Each pass examines a bounded, rotating subset of ON chunks
  (`max-chunks-per-pass`), so many registered chunks cannot spike one
  pass.
- A living, non-spectator player must be 24–128 blocks from the spawn
  point.
- Group spawns of up to 4, sizes 1/2/4 (difficulty-skewed approximation
  of vanilla's regional-difficulty sizing). Each member gets its own
  candidate spot, checked with size-aware clearance (a size-4 slime
  needs a clear 3x3 footprint) and its own zone check.
- Per-chunk caps on slimes and hostile mobs (configurable; slimes count
  toward both, and a group never exceeds either cap). These caps limit
  the engine's *additional* spawns: before spawning, the engine counts
  the slimes/hostiles currently in the chunk and spawns only up to the
  cap, and it adds nothing while the count is at or above the cap. They
  are **not** a hard limit on the standing population — slimes that hop
  in from neighbouring chunks, split into smaller slimes, or are brought
  in by other means can push the in-chunk count above the configured
  value. This is an approximation of vanilla's mob cap, **not** exact
  parity.
- Mushroom fields and deep dark are excluded; a zone blocking `SLIME`
  wins over chunk ON. If the chunk already is a vanilla slime chunk,
  the engine skips it so spawns don't double up.
- If the engine is disabled in `config.yml`, ON overrides spawn
  nothing; `/msf check` and `/msf chunk info` say so explicitly.

プラグインではバニラのシード由来スライムチャンク判定自体は書き換え
られません。ONチャンクでは上記ルールでプラグインが湧きを再現します。
モブキャップ等は近似で、バニラ完全一致ではありません。
`max-slimes-per-chunk` / `max-hostiles-per-chunk` の上限は、エンジンの
追加生成を制限する値です。生成直前にチャンク内の個体数を数え、上限に
達している間は追加生成しません。ただし常駐個体数の上限ではないため、
隣のチャンクから跳んできたスライムや分裂で増えた個体などにより、
チャンク内の個体数が設定値を超過する場合があります。

## Requirements / 動作環境

- Verified (isolated boot + basic commands, 2026-12-17, same
  v0.1.0 jar): **Paper 1.21.1 / 1.21.4 / 1.21.11** (Java 21) and
  **Paper 26.3** (Java 25, required by Paper 26.3 itself; console
  smoke only), plus **Spigot 1.21.1** (Java 21). Bot player-path
  checks (zone create/remove, mob add, chunk ON/OFF/AUTO, check)
  also passed on Paper 1.21.4 / 1.21.11 and Spigot 1.21.1.
  The full F01–F10 verification suite was run on Paper 1.21.1.
- Optional: WorldEdit 7.3.9 for wand selection (zones and bulk chunk
  overrides). WorldEdit is not required: without it, built-in
  `pos1`/`pos2` corners work for zones, and chunk overrides apply to
  your current chunk. Both configurations (with and without WorldEdit)
  are verified on Paper 1.21.1.
- Unverified / not supported: other Minecraft versions (including
  other 1.21.x releases), FAWE, Purpur. Folia is not supported.
  They may or may not work; no claim is made.

## Install / 導入

1. Drop `MobSpawnFilter-0.1.0.jar` into `plugins/` and restart.
2. (Optional) Install WorldEdit for wand selection.

Upgrading from SlimeFreeZone: copy its `zones.yml` into
`plugins/MobSpawnFilter/`. Legacy zones migrate to blocking `SLIME` only,
keeping names, world UUIDs and coordinates.

## Usage / 使い方

Select your underground base with the WorldEdit wand (`//wand`), then:

```
/msf create base              (blocks SLIME by default)
/msf create base SLIME CREEPER
/msf mob add base ZOMBIE
/msf mob remove base CREEPER
/msf mob list base
```

Without WorldEdit:

```
/msf pos1     (stand at one corner)
/msf pos2     (stand at the opposite corner)
/msf create base
```

Slime-chunk overrides (slime only):

```
/msf chunk off     (current chunk, or all chunks in your WE selection)
/msf chunk on
/msf chunk auto    (remove override)
/msf chunk info
/msf chunk list
/msf check         (vanilla / override / effective + zones here)
```

Bulk chunk operations apply to every chunk intersecting a complete
WorldEdit cuboid selection, up to 256 chunks. An incomplete or non-cuboid
selection is an error, never a silent fallback to the current chunk.

Tip: select a bit beyond your walls/floors. Under vanilla default
settings, slime chunks spawn slimes below Y=40 regardless of light level,
so torches don't help there.

## Commands / コマンド

| Command | Description |
|---|---|
| `/msf create <name> [MOB...]` | Create a zone (default mob: `SLIME`) |
| `/msf redefine <name>` | Replace a zone's area (mob list kept) |
| `/msf mob add\|remove\|list <zone> [MOB]` | Edit a zone's blocked mobs |
| `/msf chunk on\|off\|auto` | Slime-chunk override (selection or current chunk) |
| `/msf chunk info\|list` | Slime-chunk override status |
| `/msf list` | List zones |
| `/msf info <name>` | Show a zone's bounds and blocked mobs |
| `/msf remove <name>` | Delete a zone |
| `/msf show <name>` | Draw a particle outline of a zone |
| `/msf pos1` / `pos2` | Set fallback selection corners |
| `/msf check` | Vanilla/override/effective slime chunk + zones here |
| `/msf reload` | Reload config and zones |
| `/msf help` | Show help |

`/mobspawnfilter` is the full command name; `/msf` is its alias.
Zone names: 1–32 characters, letters / digits / `_` / `-`,
case-insensitively unique. Only cuboid selections are supported.
Mob names must be living mob types (e.g. `SLIME`, `CREEPER`); unknown
names and non-mobs (armor stands, boats, …) are rejected. Removing the
last mob from a zone is allowed and warned about: the zone then blocks
nothing. Console can use list/info/mob/chunk list/reload; selection-based
commands are player-only.

## Permissions / 権限

- `mobspawnfilter.admin` (default: op) — all commands, including `check`.
  `check` reveals slime chunks, which can help seed cracking, so it is
  admin-only by design. Tab completion also requires this permission.

## Config / 設定

`plugins/MobSpawnFilter/config.yml`:

```yaml
show:
  duration-seconds: 5   # particle outline duration (1-30)
  particle: END_ROD     # particle needing no extra data (DUST, BLOCK etc. fall back to END_ROD)
slime-chunk-engine:
  enabled: true
  interval-ticks: 100          # 20-12000
  attempt-probability: 0.35    # 0-1, per ON chunk per interval
  max-slimes-per-chunk: 8      # 1-128, engine spawn gate (see below)
  max-hostiles-per-chunk: 32   # 1-512 (slimes count as hostiles)
  max-chunks-per-pass: 16      # 1-256, rotating window over ON chunks
```

Invalid engine values warn and fall back to defaults; they never crash
the spawn loop. The two caps gate the engine's additional spawns only;
movement, splitting and other spawn routes can take the in-chunk count
above the configured value (see the ON-engine notes above).

## Zone storage / ゾーン保存

Zones and chunk overrides are stored in
`plugins/MobSpawnFilter/zones.yml` (schema-version 3), keyed by world
UUID (the world name is stored for display). Schema-2 and legacy
SlimeFreeZone files migrate without data loss. Saves are written to a
temp file and moved into place atomically; if atomic move is unsupported
or saving otherwise fails, the change is rolled back and reported instead
of being claimed as success. If `zones.yml` is corrupt, reload keeps the
current state, leaves the file untouched, and **suspends all writes**
(zone/mob/chunk changes and auto-UUID-binding) until a reload succeeds;
suppression and read-only commands keep working. Startup with a corrupt
file disables the plugin rather than starting empty and overwriting it.
Legacy name-only zones bind to their world when it loads, applied only
after the binding is persisted; zones whose world is not loaded stay
inactive and are never auto-deleted. Note the distinction: a zone that
already has a saved world UUID is never re-bound to a different
same-name world, but a legacy zone with no UUID yet binds to the
same-name world that is loaded at first binding — if the world was
recreated under the same name before that first binding, it binds to
the new world. A schema-3 file missing its `zones` or
`slime-chunk-overrides` section is treated as corrupt (reload keeps the
current state and suspends writes), never as empty data.

## Limitations / 制限

- Cuboid zones only (no polygons).
- Natural spawns only — a spawner farm inside a zone still works.
- Chunk overrides affect slimes only.
- Zone lookup is a simple per-world list scan; fine for typical zone
  counts. No performance guarantee is made for very large zone counts.
- Coordinates must be within X/Z ±30,000,000 and Y ±2048.

## Known unverified items / 未検証事項

The following are explicitly **not** verified for v0.1.0 and are
accepted as known limitations of this release:

- Swamp-surface slime suppression by chunk `OFF`: the OFF path is the
  same NATURAL-spawn cancellation verified directly on a vanilla slime
  chunk, and `OFF` is intended to also cover swamp surface spawns, but
  no swamp-surface spawn baseline could be observed in testing, so
  swamp suppression itself is unverified by direct observation.
- Real-client visual confirmation: the `show` particle outline drawing,
  WorldEdit wand interaction, and admin tab-completion rendering were
  verified indirectly (bot commands, error paths, task behaviour), not
  visually on a human client.
- Minecraft versions other than the verified list above (Paper
  1.21.1 / 1.21.4 / 1.21.11 / 26.3, Spigot 1.21.1), FAWE and Purpur
  are unverified; Folia is not supported (see Requirements).
  Paper 26.3 verification is console-smoke level only.

未検証事項: 湿地地表でのチャンクOFF抑制（バニラスライムチャンクでは
直接確認済みですが、湿地では湧きの基準観測ができず未検証）、
実クライアントでの目視確認（showの粒子描画、WorldEditの斧の操作感、
管理者タブ補完の表示）。検証済みはPaper 1.21.1 / 1.21.4 /
1.21.11 / 26.3（26.3はJava 25必須・コンソールスモークのみ）と
Spigot 1.21.1で、それ以外のバージョン・FAWE・Purpurは未検証、
Foliaは非対応です。

Performance note: the spawn filter is a simple per-world zone scan and
the ON engine examines a bounded, rotating subset of chunks per pass.
This is designed to stay light for typical zone/chunk counts, but no
performance guarantee is made for very large counts or other server
configurations.

## Build / ビルド

```
mvn package
```

Requires JDK 21+ (bytecode target: Java 21). Paper API 1.21.1 and
WorldEdit-Bukkit 7.3.9 are `provided` dependencies (not bundled).

## License

MobSpawnFilter is licensed under the GNU General Public License,
version 3 or (at your option) any later version (GPL-3.0-or-later) —
see [LICENSE](LICENSE). Copyright (C) 2026 Lakuna.

WorldEdit is a separate GPLv3 project and is only an optional runtime
dependency (`provided`, not bundled in this jar).
