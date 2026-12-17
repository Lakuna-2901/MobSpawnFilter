# MobSpawnFilter

Block natural spawns of chosen mob types inside selected areas on a Paper
server, and override slime chunks per chunk (ON/OFF/AUTO). One small job,
done with a WorldEdit selection (or built-in corners) — no heavy region
plugin needed.

## What it does

- **Per-zone blocked mobs**: each zone has its own list
  (`/msf create base SLIME CREEPER`, `/msf mob add|remove|list`).
  Overlapping zones: if any containing zone blocks the type, the natural
  spawn is cancelled.
- **Slime-chunk overrides per chunk**: `OFF` stops natural slime spawns in
  that chunk; `ON` emulates a slime chunk with the plugin's own spawn
  attempts; `AUTO` removes the override. Bulk-set with a WorldEdit
  selection.
- Only **natural** spawns are filtered. Spawners, spawn eggs, `/summon`,
  breeding, mob splitting and event spawns (raids, pillager patrols) are
  unaffected. Existing mobs are left alone. No block protection, no entry
  restriction.

## Supported versions

- Paper **1.21.1 / 1.21.4 / 1.21.11**, Java **21** (verified)
- Paper **26.3**, Java **25** (verified, console smoke)
- Spigot **1.21.1**, Java **21** (verified)
- WorldEdit 7.3.9 optional (works without it via `/msf pos1` / `pos2`)
- Other versions / FAWE / Purpur: untested. Folia: not supported.

## Install

1. Put `MobSpawnFilter-0.1.0.jar` in your server's `plugins/` folder.
2. Restart the server. Done — no dependencies required.

## Quick start

```text
//wand                     (WorldEdit, or use /msf pos1 and /msf pos2)
/msf create base SLIME     block natural slimes in the selection
/msf mob add base CREEPER  also block creepers
/msf chunk off             stop slime spawns in your current chunk
/msf chunk on              make your current chunk act like a slime chunk
/msf check                 show zone / slime-chunk status where you stand
```

All commands need the `mobspawnfilter.admin` permission (default: op).

## Commands

| Command | Description |
|---|---|
| `/msf create <name> [MOB...]` | Create a zone from your selection (default: SLIME) |
| `/msf list` / `/msf info <name>` | List zones / show zone details |
| `/msf remove <name>` / `/msf redefine <name>` | Delete / resize a zone |
| `/msf mob add\|remove\|list <zone> [MOB]` | Edit a zone's blocked mobs |
| `/msf chunk on\|off\|auto\|info\|list` | Slime-chunk override for a chunk (or WE selection) |
| `/msf check` | Status at your position |
| `/msf show <name>` | Outline a zone with particles |
| `/msf reload` | Reload zone data |

## Notes and limitations

- `ON` is an **emulation**: vanilla's seed-based slime-chunk determination
  cannot be rewritten by a plugin, so the plugin performs its own spawn
  attempts (overworld, below Y=40, player nearby, respecting world spawn
  restrictions and per-chunk caps). The caps limit the engine's
  *additional* spawns; movement or splitting can push counts above them.
- Precedence: server/world spawn restrictions > zone block > chunk OFF >
  chunk ON > vanilla.
- Data is stored in `plugins/MobSpawnFilter/zones.yml` with atomic saves;
  a corrupt file never overwrites your existing zones.
- Unverified: swamp-surface slime suppression could not be directly
  observed in testing (the same natural-spawn cancellation path is
  verified in real slime chunks); particle rendering of `/msf show` was
  not visually confirmed.

Detailed design, verification reports and source:
[GitHub](https://github.com/Lakuna-2901/MobSpawnFilter) — GPL-3.0-or-later.

---

# MobSpawnFilter（日本語）

Paperサーバーで、選択した範囲内の自然湧きを指定Mobだけ止めたり、
スライムチャンクをチャンクごとにON/OFF/AUTO切り替えできる軽量プラグインです。
重いリージョン系プラグインは不要です。

## できること

- **ゾーンごとに禁止Mobを指定**（`/msf create base SLIME CREEPER`、
  `/msf mob add|remove|list`）。ゾーンが重なった場合は、どれか1つで
  禁止されていれば自然湧きを止めます。
- **スライムチャンクの上書き**: `OFF`でそのチャンクのスライム自然湧きを停止、
  `ON`でスライムチャンクのように湧かせる（独自スポーンによる再現）、
  `AUTO`で解除。WorldEdit選択で一括設定も可能。
- 止めるのは**自然湧きだけ**。スポナー・スポーンエッグ・`/summon`・繁殖・
  分裂・襲撃などのイベント湧きには触れません。既存Mobもそのままです。

## 対応バージョン

- Paper **1.21.1 / 1.21.4 / 1.21.11** / Java **21**（検証済み）
- Paper **26.3** / Java **25**（検証済み、コンソールスモーク）
- Spigot **1.21.1** / Java **21**（検証済み）
- WorldEdit 7.3.9 は任意（無くても `/msf pos1` / `pos2` で登録可能）
- それ以外のバージョン / FAWE / Purpur は未検証、Foliaは非対応

## 導入

1. `MobSpawnFilter-0.1.0.jar` を `plugins/` フォルダに入れる
2. サーバーを再起動するだけ。必須の前提プラグインはありません。

## 基本操作

```text
//wand                     WorldEditの斧で範囲選択（または /msf pos1, pos2）
/msf create base SLIME     選択範囲でスライムの自然湧きを禁止
/msf mob add base CREEPER  クリーパーも追加
/msf chunk off             今いるチャンクのスライム湧きを停止
/msf chunk on              今いるチャンクをスライムチャンク化
/msf check                 現在地のゾーン／チャンク状態を表示
```

コマンドには `mobspawnfilter.admin` 権限が必要です（既定: op）。

## 注意事項

- `ON`はバニラ判定の書き換えではなく、プラグイン独自のスポーン試行による
  再現です（オーバーワールド・Y<40・プレイヤー近接・ワールドのスポーン制限と
  チャンク上限を尊重）。上限は追加生成の制限で、移動や分裂で超える場合があります。
- 優先順位: サーバー／ワールドのスポーン制限 > ゾーン禁止 > チャンクOFF >
  チャンクON > バニラ。
- データは `zones.yml` にアトミック保存され、破損ファイルで既存ゾーンが
  消えることはありません。
- 未検証: 湿地地表での抑制は直接観測できていません（同じ自然湧きキャンセル
  経路は実スライムチャンクで検証済み）。`/msf show` の粒子描画は目視未確認です。

詳細な設計・検証報告・ソース:
[GitHub](https://github.com/Lakuna-2901/MobSpawnFilter) — GPL-3.0-or-later
