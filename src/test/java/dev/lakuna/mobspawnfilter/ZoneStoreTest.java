package dev.lakuna.mobspawnfilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZoneStoreTest {

    private static final UUID WORLD = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @TempDir
    Path dir;

    private File zonesFile() {
        return dir.resolve("zones.yml").toFile();
    }

    private void write(String content) throws IOException {
        Files.writeString(zonesFile().toPath(), content, StandardCharsets.UTF_8);
    }

    private static String legacyZoneYaml(String name, String extra) {
        return "zones:\n  " + name + ":\n    world: world\n" + extra
                + "    min-x: 0\n    min-y: -64\n    min-z: 0\n"
                + "    max-x: 15\n    max-y: 39\n    max-z: 15\n";
    }

    private static ZoneStore.State stateOf(Zone... zones) {
        Map<String, Zone> map = new LinkedHashMap<>();
        for (Zone z : zones) {
            map.put(z.name().toLowerCase(), z);
        }
        return new ZoneStore.State(map, new LinkedHashMap<>());
    }

    // -------------------------------------------------------------- load: valid

    @Test
    void missingFileLoadsAsZeroZones() throws Exception {
        assertTrue(ZoneStore.load(zonesFile()).state().zones().isEmpty());
    }

    @Test
    void validEmptyFilesLoadAsZeroZones() throws Exception {
        write("");
        assertTrue(ZoneStore.load(zonesFile()).state().zones().isEmpty());
        write("zones: {}\n");
        assertTrue(ZoneStore.load(zonesFile()).state().zones().isEmpty());
        write("# only a comment\n");
        assertTrue(ZoneStore.load(zonesFile()).state().zones().isEmpty());
        write("schema-version: 3\nzones: {}\nslime-chunk-overrides: []\n");
        assertTrue(ZoneStore.load(zonesFile()).state().zones().isEmpty());
    }

    @Test
    void legacyFileMigratesToSlimeOnly() throws Exception {
        write(legacyZoneYaml("base", "    world-uuid: " + WORLD + "\n")
                + "  legacy:\n    world: world_nether\n"
                + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                + "    max-x: 1\n    max-y: 1\n    max-z: 1\n");
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        assertTrue(loaded.legacyFormat());
        assertEquals(2, loaded.state().zones().size());
        assertEquals(WORLD, loaded.state().zones().get("base").worldUuid());
        assertEquals(EnumSet.of(EntityType.SLIME),
                loaded.state().zones().get("base").blockedMobs());
        assertFalse(loaded.state().zones().get("legacy").isBound());
        assertTrue(loaded.state().overrides().isEmpty());
    }

    @Test
    void schema2FileLoadsAndMigrates() throws Exception {
        write("schema-version: 2\nzones:\n  base:\n    world: world\n"
                + "    world-uuid: " + WORLD + "\n"
                + "    min-x: 0\n    min-y: -64\n    min-z: 0\n"
                + "    max-x: 15\n    max-y: 39\n    max-z: 15\n"
                + "    blocked-mobs: [SLIME, creeper]\n");
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        assertTrue(loaded.legacyFormat()); // needs schema bump on save
        assertEquals(EnumSet.of(EntityType.SLIME, EntityType.CREEPER),
                loaded.state().zones().get("base").blockedMobs());
        assertTrue(loaded.state().overrides().isEmpty());
    }

    @Test
    void schema3EmptyBlockedListIsValidAndDistinctFromMissing() throws Exception {
        write("schema-version: 3\nzones:\n  base:\n    world: world\n"
                + "    world-uuid: " + WORLD + "\n"
                + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                + "    max-x: 1\n    max-y: 1\n    max-z: 1\n"
                + "    blocked-mobs: []\n"
                + "slime-chunk-overrides: []\n");
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        assertFalse(loaded.legacyFormat());
        assertTrue(loaded.state().zones().get("base").blockedMobs().isEmpty());
    }

    // -------------------------------------------------------------- load: corrupt

    @Test
    void corruptYamlFailsInsteadOfReturningEmpty() throws Exception {
        write("zones:\n  base: [unclosed\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void contentWithoutZonesSectionFails() throws Exception {
        write("something-else: true\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write("zones: 5\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void unknownSchemaRejected() throws Exception {
        write("schema-version: 99\nzones: {}\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write("schema-version: '3'\nzones: {}\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write("schema-version: 1\nzones: {}\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void schema2MissingBlockedMobsRejected() throws Exception {
        write("schema-version: 2\n" + legacyZoneYaml("base", ""));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void schema3MissingOverridesRejected() throws Exception {
        write("schema-version: 3\nzones: {}\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void schema3MissingSectionsRejectedNotTreatedAsEmpty() throws Exception {
        // R08/T47: schema-version alone is corrupt, not empty data.
        write("schema-version: 3\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        // Overrides without zones.
        write("schema-version: 3\nslime-chunk-overrides: []\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        // Zones present but overrides section missing (non-empty zones).
        write("schema-version: 3\nzones:\n  base:\n    world: world\n"
                + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                + "    max-x: 1\n    max-y: 1\n    max-z: 1\n"
                + "    blocked-mobs: [SLIME]\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        // The valid schema-3 empty form still loads as zero.
        write("schema-version: 3\nzones: {}\nslime-chunk-overrides: []\n");
        ZoneStore.LoadResult empty = ZoneStore.load(zonesFile());
        assertTrue(empty.state().zones().isEmpty());
        assertTrue(empty.state().overrides().isEmpty());
        // Schema-2 file with only the version line is likewise corrupt.
        write("schema-version: 2\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void overrideChunkCoordRangeEnforcedOnLoad() throws Exception {
        String head = "schema-version: 3\nzones: {}\nslime-chunk-overrides:\n"
                + "  - world: world\n    world-uuid: " + WORLD + "\n";
        int max = SlimeChunkOverride.MAX_CHUNK_COORD;
        write(head + "    chunk-x: " + max + "\n    chunk-z: " + (-max)
                + "\n    mode: FORCE_ON\n");
        assertEquals(1, ZoneStore.load(zonesFile()).state().overrides().size());
        write(head + "    chunk-x: " + (max + 1) + "\n    chunk-z: 0\n    mode: FORCE_ON\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    chunk-x: 0\n    chunk-z: " + (-max - 1) + "\n    mode: FORCE_OFF\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void invalidBlockedMobsRejected() throws Exception {
        String head = "schema-version: 3\nzones:\n  base:\n    world: world\n"
                + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                + "    max-x: 1\n    max-y: 1\n    max-z: 1\n";
        String tail = "slime-chunk-overrides: []\n";
        write(head + "    blocked-mobs: [NOT_A_MOB]\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    blocked-mobs: [ARMOR_STAND]\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    blocked-mobs: [SLIME, slime]\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    blocked-mobs: SLIME\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    blocked-mobs: [42]\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "    blocked-mobs:\n" + tail);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void missingFieldRejected() throws Exception {
        write("zones:\n  base:\n    world: world\n    min-x: 0\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void wrongTypesRejected() throws Exception {
        write(legacyZoneYaml("base", "").replace("min-x: 0", "min-x: '0'"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(legacyZoneYaml("base", "").replace("min-x: 0", "min-x: 0.5"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(legacyZoneYaml("base", "").replace("world: world", "world: 42"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(legacyZoneYaml("base", "    world-uuid: not-a-uuid\n"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void duplicateNameCaseInsensitiveRejected() throws Exception {
        String one = legacyZoneYaml("Base", "");
        String two = "  base:\n    world: world\n"
                + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                + "    max-x: 1\n    max-y: 1\n    max-z: 1\n";
        write(one + two);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void outOfRangeCoordinateRejected() throws Exception {
        write(legacyZoneYaml("base", "").replace("max-x: 15", "max-x: 30000001"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(legacyZoneYaml("base", "").replace("max-y: 39", "max-y: 99999"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
    }

    @Test
    void failedLoadPreservesFile() throws Exception {
        String corrupt = "zones:\n  base: [unclosed\n";
        write(corrupt);
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        assertEquals(corrupt, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
    }

    // -------------------------------------------------------------- overrides load

    @Test
    void overridesRoundTrip() throws Exception {
        ZoneStore.State state = stateOf(
                Zone.of("base", WORLD, "world", 0, -64, 0, 15, 39, 15,
                        EnumSet.of(EntityType.SLIME, EntityType.CREEPER)));
        state.overrides().put(new SlimeChunkOverride.Key(WORLD, 3, -2),
                new SlimeChunkOverride(WORLD, "world", 3, -2, SlimeChunkOverride.Mode.ON));
        state.overrides().put(new SlimeChunkOverride.Key(WORLD, 4, -2),
                new SlimeChunkOverride(WORLD, "world", 4, -2, SlimeChunkOverride.Mode.OFF));
        ZoneStore.save(zonesFile(), state);
        String content = Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8);
        assertTrue(content.contains("schema-version: 3"), content);
        // Plain ON would round-trip as a YAML 1.1 boolean on the server.
        assertTrue(content.contains("FORCE_ON"), content);
        assertTrue(content.contains("FORCE_OFF"), content);
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        assertFalse(loaded.legacyFormat());
        assertEquals(state.zones(), loaded.state().zones());
        assertEquals(state.overrides(), loaded.state().overrides());
        try (var stream = Files.list(dir)) {
            assertEquals(List.of("zones.yml"),
                    stream.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void overrideModeAcceptsYamlBooleansAndForceStrings() throws Exception {
        String head = "schema-version: 3\nzones: {}\nslime-chunk-overrides:\n";
        write(head + "  - world: world\n    world-uuid: " + WORLD
                + "\n    chunk-x: 0\n    chunk-z: 0\n    mode: ON\n"
                + "  - world: world\n    world-uuid: " + WORLD
                + "\n    chunk-x: 1\n    chunk-z: 0\n    mode: OFF\n");
        var overrides = ZoneStore.load(zonesFile()).state().overrides();
        assertEquals(SlimeChunkOverride.Mode.ON,
                overrides.get(new SlimeChunkOverride.Key(WORLD, 0, 0)).mode());
        assertEquals(SlimeChunkOverride.Mode.OFF,
                overrides.get(new SlimeChunkOverride.Key(WORLD, 1, 0)).mode());
    }

    @Test
    void invalidOverridesRejected() throws Exception {
        String head = "schema-version: 3\nzones: {}\nslime-chunk-overrides:\n";
        write(head + "  - world: world\n    chunk-x: 0\n    chunk-z: 0\n    mode: ON\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile())); // no uuid
        write(head + "  - world: world\n    world-uuid: " + WORLD
                + "\n    chunk-x: 0\n    chunk-z: 0\n    mode: MAYBE\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        write(head + "  - world: world\n    world-uuid: " + WORLD
                + "\n    chunk-x: '0'\n    chunk-z: 0\n    mode: ON\n");
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile()));
        String entry = "  - world: world\n    world-uuid: " + WORLD
                + "\n    chunk-x: 0\n    chunk-z: 0\n    mode: ON\n";
        write(head + entry + entry.replace("ON", "OFF"));
        assertThrows(ZoneStore.ZoneStoreException.class, () -> ZoneStore.load(zonesFile())); // duplicate
    }

    // -------------------------------------------------------------- save

    @Test
    void saveEmptyRoundTripsAsZero() throws Exception {
        ZoneStore.save(zonesFile(), ZoneStore.State.empty());
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        assertTrue(loaded.state().zones().isEmpty());
        assertTrue(loaded.state().overrides().isEmpty());
    }

    @Test
    void atomicMoveUnsupportedRefusesAndKeepsOriginal() throws Exception {
        ZoneStore.State original = stateOf(
                Zone.ofSlimeOnly("base", WORLD, "world", 0, 0, 0, 15, 39, 15));
        ZoneStore.save(zonesFile(), original);
        String before = Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8);

        ZoneStore.FileMover unsupported = (temp, target) -> {
            throw new AtomicMoveNotSupportedException(
                    temp.toString(), target.toString(), "simulated");
        };
        assertThrows(AtomicMoveNotSupportedException.class,
                () -> ZoneStore.save(zonesFile(), ZoneStore.State.empty(), unsupported));
        assertEquals(before, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
        assertEquals(original.zones(), ZoneStore.load(zonesFile()).state().zones());
        try (var stream = Files.list(dir)) {
            assertEquals(List.of("zones.yml"),
                    stream.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void saveFailureLeavesOriginalFileUntouched() throws Exception {
        ZoneStore.State state = stateOf(
                Zone.ofSlimeOnly("base", WORLD, "world", 0, 0, 0, 15, 39, 15));
        ZoneStore.save(zonesFile(), state);
        String original = Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8);

        assumeFalse(Files.isWritable(dir) && System.getProperty("user.name").equals("root"));
        dir.toFile().setWritable(false);
        try {
            assumeFalse(Files.isWritable(dir));
            assertThrows(IOException.class,
                    () -> ZoneStore.save(zonesFile(), ZoneStore.State.empty()));
        } finally {
            dir.toFile().setWritable(true);
        }
        assertEquals(original, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
        assertEquals(state.zones(), ZoneStore.load(zonesFile()).state().zones());
    }

    // -------------------------------------------------------------- migration binding

    @Test
    void legacyZoneBindsToLoadedWorldByName() {
        Map<String, Zone> zones = new HashMap<>();
        zones.put("base", Zone.ofSlimeOnly("base", null, "world", 0, 0, 0, 15, 39, 15));
        var result = ZoneStore.reconcile(zones,
                List.of(new ZoneStore.WorldRef("world", WORLD)));
        assertTrue(result.changed());
        assertEquals(WORLD, result.zones().get("base").worldUuid());
        assertEquals(EnumSet.of(EntityType.SLIME), result.zones().get("base").blockedMobs());
    }

    @Test
    void legacyZoneStaysUnboundWhenWorldNotLoaded() {
        Map<String, Zone> zones = new HashMap<>();
        zones.put("base", Zone.ofSlimeOnly("base", null, "world", 0, 0, 0, 15, 39, 15));
        var result = ZoneStore.reconcile(zones,
                List.of(new ZoneStore.WorldRef("world_nether", OTHER)));
        assertFalse(result.changed());
        assertFalse(result.zones().get("base").isBound());
        assertEquals(1, result.zones().size());
    }

    @Test
    void boundZoneNotReboundToSameNameRecreatedWorld() {
        Map<String, Zone> zones = new HashMap<>();
        zones.put("base", Zone.ofSlimeOnly("base", WORLD, "world", 0, 0, 0, 15, 39, 15));
        var result = ZoneStore.reconcile(zones,
                List.of(new ZoneStore.WorldRef("world", OTHER)));
        assertFalse(result.changed());
        assertEquals(WORLD, result.zones().get("base").worldUuid());
        assertFalse(result.zones().get("base").contains(OTHER, 8, 10, 8));
    }

    @Test
    void boundZoneDisplayNameFollowsWorldRename() {
        Map<String, Zone> zones = new HashMap<>();
        zones.put("base", Zone.ofSlimeOnly("base", WORLD, "old_name", 0, 0, 0, 15, 39, 15));
        var result = ZoneStore.reconcile(zones,
                List.of(new ZoneStore.WorldRef("new_name", WORLD)));
        assertTrue(result.changed());
        assertEquals("new_name", result.zones().get("base").worldName());
        assertEquals(WORLD, result.zones().get("base").worldUuid());
    }
}
