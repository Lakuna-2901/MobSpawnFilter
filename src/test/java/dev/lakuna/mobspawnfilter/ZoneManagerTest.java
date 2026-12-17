package dev.lakuna.mobspawnfilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** R01 (reload-failure write suspension), R02 (atomic-only save), R03 (binding). */
class ZoneManagerTest {

    private static final UUID WORLD = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @TempDir
    Path dir;

    private File zonesFile() {
        return dir.resolve("zones.yml").toFile();
    }

    private static ZoneStore.State stateWith(Zone zone) {
        Map<String, Zone> zones = new LinkedHashMap<>();
        zones.put(zone.name().toLowerCase(), zone);
        return new ZoneStore.State(zones, new LinkedHashMap<>());
    }

    private ZoneManager managerWithBase() throws Exception {
        Zone base = Zone.of("base", WORLD, "world", 0, -64, 0, 15, 39, 15,
                EnumSet.of(EntityType.SLIME, EntityType.CREEPER));
        ZoneStore.save(zonesFile(), stateWith(base));
        return new ZoneManager(zonesFile(), ZoneStore.load(zonesFile()).state());
    }

    @Test
    void reloadFailureSuspendsWritesUntilSuccessfulReload() throws Exception {
        ZoneManager manager = managerWithBase();
        String corrupt = "zones:\n  base: [unclosed\n";
        Files.writeString(zonesFile().toPath(), corrupt, StandardCharsets.UTF_8);

        ZoneManager.ReloadOutcome outcome = manager.reload(List.of());
        assertFalse(outcome.success());
        assertTrue(manager.writesSuspended());
        // Suppression state retained.
        assertEquals(1, manager.zones().size());
        assertTrue(manager.zones().get("base").blocks(EntityType.CREEPER));

        // Zone write refused; corrupt file untouched.
        ZoneStore.State next = stateWith(
                Zone.ofSlimeOnly("extra", WORLD, "world", 0, 0, 0, 1, 1, 1));
        assertThrows(ZoneManager.WritesSuspendedException.class, () -> manager.commit(next));
        assertEquals(corrupt, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
        assertEquals(1, manager.zones().size());

        // Chunk-override write also refused (same commit path).
        ZoneStore.State withOverride = new ZoneStore.State(
                new LinkedHashMap<>(manager.zones()), new LinkedHashMap<>());
        withOverride.overrides().put(new SlimeChunkOverride.Key(WORLD, 0, 0),
                new SlimeChunkOverride(WORLD, "world", 0, 0, SlimeChunkOverride.Mode.OFF));
        assertThrows(ZoneManager.WritesSuspendedException.class,
                () -> manager.commit(withOverride));
        assertTrue(manager.overrides().isEmpty());

        // Auto-binding also suspended.
        assertEquals(ZoneManager.ReconcileOutcome.SUSPENDED,
                manager.reconcileAndPersist(List.of(new ZoneStore.WorldRef("world", WORLD))));

        // Fix the file; successful reload re-enables writes.
        ZoneStore.save(zonesFile(), stateWith(manager.zones().get("base")));
        ZoneManager.ReloadOutcome fixed = manager.reload(List.of());
        assertTrue(fixed.success());
        assertFalse(manager.writesSuspended());
        manager.commit(withOverride);
        assertEquals(1, manager.overrides().size());
    }

    @Test
    void schema3MissingSectionsReloadSuspendsWrites() throws Exception {
        // R08/T47: a truncated schema-3 file must trip the R01 write
        // protection instead of loading as empty and being overwritten.
        ZoneManager manager = managerWithBase();
        String truncated = "schema-version: 3\n";
        Files.writeString(zonesFile().toPath(), truncated, StandardCharsets.UTF_8);

        ZoneManager.ReloadOutcome outcome = manager.reload(List.of());
        assertFalse(outcome.success());
        assertTrue(manager.writesSuspended());
        assertEquals(1, manager.zones().size()); // live state retained
        ZoneStore.State next = stateWith(
                Zone.ofSlimeOnly("extra", WORLD, "world", 0, 0, 0, 1, 1, 1));
        assertThrows(ZoneManager.WritesSuspendedException.class, () -> manager.commit(next));
        assertEquals(truncated, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void commitSaveFailureRollsBackMobAndOverrideChanges() throws Exception {
        AtomicBoolean fail = new AtomicBoolean(false);
        ZoneStore.FileMover mover = (temp, target) -> {
            if (fail.get()) {
                throw new AtomicMoveNotSupportedException(
                        temp.toString(), target.toString(), "simulated");
            }
            ZoneStore.ATOMIC_MOVER.move(temp, target);
        };
        Zone base = Zone.ofSlimeOnly("base", WORLD, "world", 0, 0, 0, 15, 39, 15);
        ZoneStore.save(zonesFile(), stateWith(base), mover);
        String before = Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8);
        ZoneManager manager = new ZoneManager(zonesFile(), stateWith(base), mover);

        fail.set(true);
        // Mob add candidate.
        ZoneStore.State next = stateWith(base.withBlockedMobs(
                EnumSet.of(EntityType.SLIME, EntityType.ZOMBIE)));
        assertThrows(IOException.class, () -> manager.commit(next));
        assertEquals(EnumSet.of(EntityType.SLIME), manager.zones().get("base").blockedMobs());
        // Override candidate.
        ZoneStore.State withOverride = stateWith(base);
        withOverride.overrides().put(new SlimeChunkOverride.Key(WORLD, 1, 1),
                new SlimeChunkOverride(WORLD, "world", 1, 1, SlimeChunkOverride.Mode.ON));
        assertThrows(IOException.class, () -> manager.commit(withOverride));
        assertTrue(manager.overrides().isEmpty());
        assertEquals(before, Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void bindingAppliedOnlyAfterSaveSuccess() throws Exception {
        Zone legacy = Zone.ofSlimeOnly("base", null, "world", 0, 0, 0, 15, 39, 15);
        AtomicBoolean fail = new AtomicBoolean(true);
        ZoneStore.FileMover mover = (temp, target) -> {
            if (fail.get()) {
                throw new IOException("simulated save failure");
            }
            ZoneStore.ATOMIC_MOVER.move(temp, target);
        };
        ZoneManager manager = new ZoneManager(zonesFile(), stateWith(legacy), mover);

        ZoneManager.ReconcileOutcome outcome =
                manager.reconcileAndPersist(List.of(new ZoneStore.WorldRef("world", WORLD)));
        assertEquals(ZoneManager.ReconcileOutcome.SAVE_FAILED, outcome);
        // Still unbound in memory: a restart cannot bind it elsewhere.
        assertFalse(manager.zones().get("base").isBound());

        fail.set(false);
        outcome = manager.reconcileAndPersist(List.of(new ZoneStore.WorldRef("world", WORLD)));
        assertEquals(ZoneManager.ReconcileOutcome.APPLIED, outcome);
        assertEquals(WORLD, manager.zones().get("base").worldUuid());
        // And persisted.
        assertEquals(WORLD, ZoneStore.load(zonesFile()).state().zones().get("base").worldUuid());
    }

    @Test
    void legacyMigrationSaveFailureKeepsMigratedMobsButNotBinding() throws Exception {
        Files.writeString(zonesFile().toPath(),
                "zones:\n  base:\n    world: world\n"
                        + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                        + "    max-x: 15\n    max-y: 39\n    max-z: 15\n",
                StandardCharsets.UTF_8);
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        ZoneStore.FileMover failing = (temp, target) -> {
            throw new IOException("simulated");
        };
        ZoneManager manager = new ZoneManager(zonesFile(), loaded.state(), failing);
        boolean deferred = manager.initialize(loaded,
                List.of(new ZoneStore.WorldRef("world", WORLD)));
        assertTrue(deferred);
        assertEquals(EnumSet.of(EntityType.SLIME), manager.zones().get("base").blockedMobs());
        assertFalse(manager.zones().get("base").isBound());
        // Original legacy file untouched.
        assertTrue(Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8)
                .startsWith("zones:"));
    }

    @Test
    void legacyMigrationPersistsSchema3OnInitialize() throws Exception {
        Files.writeString(zonesFile().toPath(),
                "zones:\n  base:\n    world: world\n    world-uuid: " + WORLD + "\n"
                        + "    min-x: 0\n    min-y: 0\n    min-z: 0\n"
                        + "    max-x: 15\n    max-y: 39\n    max-z: 15\n",
                StandardCharsets.UTF_8);
        ZoneStore.LoadResult loaded = ZoneStore.load(zonesFile());
        ZoneManager manager = new ZoneManager(zonesFile(), loaded.state());
        boolean deferred = manager.initialize(loaded,
                List.of(new ZoneStore.WorldRef("world", WORLD)));
        assertFalse(deferred);
        String content = Files.readString(zonesFile().toPath(), StandardCharsets.UTF_8);
        assertTrue(content.contains("schema-version: 3"), content);
        assertTrue(content.contains("SLIME"), content);
        assertEquals(WORLD, manager.zones().get("base").worldUuid());
        assertFalse(manager.zones().get("base").contains(OTHER, 8, 10, 8));
    }
}
