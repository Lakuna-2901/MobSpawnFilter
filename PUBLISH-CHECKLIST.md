# Publish checklist — MobSpawnFilter v0.1.0

Status: **published on GitHub, Modrinth listing under review
(2026-12-17)**. ChatGPT final review gave overall PASS and technical
approval for v0.1.0 publication on 2026-12-17. Compatibility smoke
for Paper 1.21.4 / 1.21.11 / 26.3 and Spigot 1.21.1 was added
2026-12-17 (see below). Remaining: Modrinth review outcome and the
icon (see bottom).

Final artifact: `MobSpawnFilter-0.1.0.jar`, 79,024 bytes,
SHA256 `7f5ed79026912369d5493b811b824d5c13561f65fd83037d99452f4e0872369b`.
Verified target: Paper 1.21.1 / Java 21 (full suite), WorldEdit
7.3.9 optional (verified with and without). Also verified
2026-12-17 with the same jar: Paper 1.21.4 / 1.21.11 (Java 21,
boot + Bot checks), Paper 26.3 (Java 25, console smoke only),
Spigot 1.21.1 (Java 21, boot + Bot checks). Other versions / FAWE /
Purpur unverified, Folia not supported. Known unverified items accepted for
v0.1.0: swamp-surface OFF suppression by direct observation, and
real-client visual confirmation (show particles, wand interaction,
admin tab-completion rendering). See RELEASE-NOTES.md and REPORT.md.

## Decisions / checks (all done)

- [x] ChatGPT re-review rc.1 (2026-12-17): PARTIAL, R04–R08 must-fix.
- [x] ChatGPT re-review rc.2 (2026-12-17): PARTIAL, R09/R10 must-fix.
- [x] ChatGPT re-review rc.3 (2026-12-17): implementation PASS,
      R01–R10 CLOSED, final verification F01–F10 approved.
- [x] Final verification F01–F10 done (2026-12-17, REPORT.md);
      swamp-surface and real-client visuals accepted as unverified.
- [x] ChatGPT final review of F01–F10 (2026-12-17): overall PASS,
      technical approval for v0.1.0 publication.
- [x] Final name: `MobSpawnFilter` (confirmed by RappiDappi).
      Name re-check 2026-12-17 21:03 JST by Lakuna: Modrinth search
      `MobSpawnFilter` 0 hits, slugs `mob-spawn-filter` and
      `mobspawnfilter` 404 (api.modrinth.com v2); Hangar project
      `MobSpawnFilter` 404 and search count 0 (hangar.papermc.io
      api/v1); SpigotMC via Spiget search empty/404
      (api.spiget.org v2); GitHub repository name search returns only
      our own Lakuna-2901/MobSpawnFilter. Registry APIs only; not a
      guarantee at listing time — re-verify when creating listings.
- [x] Versions to claim: Paper 1.21.1 / 1.21.4 / 1.21.11 / 26.3 and
      Spigot 1.21.1 (verified 2026-12-17, scope per README),
      WorldEdit 7.3.9 optional. Other versions / FAWE / Purpur
      unverified and listed as such; Folia not supported.
      Modrinth game_versions may list: 1.21.1, 1.21.4, 1.21.11, 26.3
      (loaders: paper; spigot verified for 1.21.1).
- [x] License: **GPL-3.0-or-later**, copyright (C) 2026 Lakuna, full
      GPL-3.0 text in LICENSE (header updated to MobSpawnFilter).
      README, pom.xml and plugin.yml carry the same license/author.
      WorldEdit remains a separate `provided` dependency, not bundled.
      Corresponding source is this repository.
- [x] v0.1.0 release preparation: pom.xml/plugin.yml version 0.1.0,
      README jar name and unverified-items section, RELEASE-NOTES.md,
      final jar built and regression-tested (JUnit 61/61, Java 21
      isolated Paper 1.21.1 boot + basic commands with and without
      WorldEdit, no SEVERE/Exception), SHA256 recorded above.
      No Java source or config-value changes from rc.3.

## Remaining: publication operations only

- [ ] Icon / banner image
- [ ] Make Lakuna-2901/MobSpawnFilter public, tag `v0.1.0`,
      create a GitHub release with `MobSpawnFilter-0.1.0.jar`
      (verify SHA256 above before uploading)
- [ ] Create Hangar + Modrinth projects (re-verify name availability
      at creation), upload jar, paste listing text below
- [ ] Announce (Discord AI鯖 / wherever RappiDappi wants)

## Suggested listing metadata

- Categories: Admin Tools / Mechanics (Hangar), `management`, `utility` (Modrinth)
- Tags/keywords: mob spawn control, slime chunk, WorldEdit, lightweight, region
- Platforms: Paper 1.21.1 / 1.21.4 / 1.21.11 / 26.3, Spigot 1.21.1
  (verified, scope per README). Purpur/FAWE unverified, Folia not
  supported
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
