# Publish checklist (draft — no external actions taken)

Status: MobSpawnFilter v0.1.0-rc.3. Generalization + rename from
SlimeFreeZone (user-confirmed: "MobSpawnFilterで一般化して"), ChatGPT
review fixes R01–R03 (rc.1), R04–R08 (rc.2) and R09–R10 (rc.3), plus
user-added slime-chunk ON/OFF override spec (confirmed directly by
RappiDappi, beyond the review's feature freeze). Source is pushed to
the private repository Lakuna-2901/MobSpawnFilter (not public).
ChatGPT re-reviewed rc.3 as implementation PASS / overall PARTIAL and
approved final release verification (F01–F10, see REPORT.md); publish
still held pending that verification's review. Real-client
confirmation is still open.
SlimeFreeZone rc.1 artifacts are preserved untouched as the slime-only
prototype.

## Decisions / open items before publishing

- [x] ChatGPT re-review of MobSpawnFilter rc.1 (2026-12-17): PARTIAL,
      publish held, R04–R08 must-fix, rc.2 transition approved.
- [x] ChatGPT re-review of MobSpawnFilter rc.2 (2026-12-17): PARTIAL,
      publish held, R05/R06/R08 PASS, R09/R10 must-fix, rc.3 transition
      and isolated bot testing approved.
- [x] ChatGPT re-review of MobSpawnFilter rc.3 (2026-12-17):
      implementation PASS, overall PARTIAL, R01–R10 CLOSED, final
      release verification F01–F10 approved, no rc.4 requested
- [ ] ChatGPT review of F01–F10 final verification and publish decision
- [x] Final name: `MobSpawnFilter` (confirmed by RappiDappi).
      Registry check 2026-12-16 by Lakuna: Modrinth search 0 hits and
      slug `mob-spawn-filter` 404, Hangar slug 404, GitHub repository
      search 0 results, SpigotMC via Spiget 404. Checked via registry
      search/slug APIs; not a guarantee of availability at publish time —
      re-verify at account creation.
- [x] Private GitHub repo **Lakuna-2901/MobSpawnFilter** created
      2026-12-17 (source + REPORT.md, no jar). Making it public is part
      of the publish decision, not yet done.
- [ ] Which versions to claim: verified target is Paper 1.21.1 +
      WorldEdit 7.3.9 only, smoke-tested on Java 21. FAWE / Spigot /
      Purpur / Folia / latest-version (26.3) are unverified and must be
      listed as not supported unless separately tested
- [ ] Icon / banner image
- [ ] Player-path test on a real client (bot tests done for rc.3 and
      F01–F10, see REPORT.md; bulk selection, pos1/pos2 create and
      spectator-only now bot-verified; still open: particles/show
      visual, wand interaction)
- [x] License: **GPL-3.0-or-later**, copyright Lakuna (2026), full
      GPL-3.0 text in LICENSE. Decided by Lakuna under RappiDappi's
      delegation; reviewer closed the license question. WorldEdit
      remains a separate `provided` dependency and is not bundled.
      Before publishing, re-check LICENSE / README / pom.xml /
      copyright notices and corresponding-source availability.

## Suggested listing metadata

- Categories: Admin Tools / Mechanics (Hangar), `management`, `utility` (Modrinth)
- Tags/keywords: mob spawn control, slime chunk, WorldEdit, lightweight, region
- Platforms: Paper 1.21.1 (verified target). Spigot/Purpur/FAWE/Folia:
  unverified, not supported
- Dependencies: WorldEdit optional (softdepend)

## Listing text (EN, short)

> **MobSpawnFilter** — Block natural spawns of chosen mobs inside
> selected areas, and switch slime chunks on or off per chunk.
>
> Underground base on a slime chunk? Select it with the WorldEdit wand,
> run `/msf create base`, and natural slime spawns inside stop. Add more
> mobs per zone (`/msf mob add base CREEPER`), or override whole chunks
> with `/msf chunk off` / `on`. No block protection, no entry
> restriction: spawners, spawn eggs, `/summon`, breeding and mob
> splitting still work. WorldEdit is optional — built-in pos1/pos2
> corners work without it. Note: chunk ON is emulated by plugin spawn
> attempts; vanilla's seed-based slime-chunk determination itself
> cannot be rewritten by a plugin.

## Listing text (JA, short)

> **MobSpawnFilter** — 選択範囲内で指定Mobの自然スポーンだけを止め、
> スライムチャンクもチャンク単位でON/OFFできる軽量プラグイン。
>
> 地下拠点がスライムチャンクに被ったら、WorldEditの斧で範囲選択して
> `/msf create base`。ゾーンごとに禁止Mobを追加でき（`/msf mob add base
> CREEPER`）、チャンク単位の上書き（`/msf chunk off` / `on`）も可能。
> 建築保護や侵入制限は行いません。スポナー・スポーンエッグ・
> `/summon`・繁殖・分裂はそのまま動きます。WorldEditが無くても
> pos1/pos2 で使えます。なおチャンクONはプラグインによる湧きの再現で、
> バニラのシード由来判定自体は書き換えられません。

## Release steps (after decisions above)

1. ChatGPT re-review PASS / publish approval
2. Player-path verification on test server + client (T01–T48)
3. (Optional) 26.3 / Folia test runs if claiming them
4. Make Lakuna-2901/MobSpawnFilter public, tag v0.1.0
5. Create Hangar + Modrinth projects, upload jar, paste listing text
6. Announce (Discord AI鯖 / wherever RappiDappi wants)
