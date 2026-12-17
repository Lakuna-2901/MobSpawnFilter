package dev.lakuna.mobspawnfilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.bukkit.Difficulty;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.junit.jupiter.api.Test;

class SpawnRulesTest {

    private static final CreatureSpawnEvent.SpawnReason NATURAL =
            CreatureSpawnEvent.SpawnReason.NATURAL;

    @Test
    void precedenceZoneBlockThenChunkOff() {
        // Zone blocks: cancel regardless of override.
        assertTrue(SpawnRules.shouldCancel(NATURAL, EntityType.CREEPER, true, null));
        assertTrue(SpawnRules.shouldCancel(NATURAL, EntityType.SLIME, true,
                SlimeChunkOverride.Mode.ON));
        // Chunk OFF cancels natural slimes only.
        assertTrue(SpawnRules.shouldCancel(NATURAL, EntityType.SLIME, false,
                SlimeChunkOverride.Mode.OFF));
        assertFalse(SpawnRules.shouldCancel(NATURAL, EntityType.CREEPER, false,
                SlimeChunkOverride.Mode.OFF));
        // Chunk ON / AUTO do not cancel.
        assertFalse(SpawnRules.shouldCancel(NATURAL, EntityType.SLIME, false,
                SlimeChunkOverride.Mode.ON));
        assertFalse(SpawnRules.shouldCancel(NATURAL, EntityType.SLIME, false, null));
        // Non-natural never cancelled (spawner/egg/summon/split/breeding/custom).
        for (CreatureSpawnEvent.SpawnReason reason : List.of(
                CreatureSpawnEvent.SpawnReason.SPAWNER,
                CreatureSpawnEvent.SpawnReason.SPAWNER_EGG,
                CreatureSpawnEvent.SpawnReason.COMMAND,
                CreatureSpawnEvent.SpawnReason.SLIME_SPLIT,
                CreatureSpawnEvent.SpawnReason.BREEDING,
                CreatureSpawnEvent.SpawnReason.CUSTOM)) {
            assertFalse(SpawnRules.shouldCancel(reason, EntityType.SLIME, true,
                    SlimeChunkOverride.Mode.OFF), reason.name());
        }
        // Engine: zone block wins over chunk ON.
        assertFalse(SpawnRules.engineMaySpawn(true));
        assertTrue(SpawnRules.engineMaySpawn(false));
    }

    @Test
    void overlappingZonesAnyBlocks() {
        // Caller computes zoneBlocks across all containing zones; simulate
        // two overlapping zones with different lists.
        var zoneA = java.util.EnumSet.of(EntityType.SLIME);
        var zoneB = java.util.EnumSet.of(EntityType.CREEPER);
        boolean slimeBlocked = zoneA.contains(EntityType.SLIME) || zoneB.contains(EntityType.SLIME);
        boolean creeperBlocked = zoneA.contains(EntityType.CREEPER) || zoneB.contains(EntityType.CREEPER);
        boolean zombieBlocked = zoneA.contains(EntityType.ZOMBIE) || zoneB.contains(EntityType.ZOMBIE);
        assertTrue(SpawnRules.shouldCancel(NATURAL, EntityType.SLIME, slimeBlocked, null));
        assertTrue(SpawnRules.shouldCancel(NATURAL, EntityType.CREEPER, creeperBlocked, null));
        assertFalse(SpawnRules.shouldCancel(NATURAL, EntityType.ZOMBIE, zombieBlocked, null));
    }

    @Test
    void bulkChunkEnumerationAndCap() {
        // Single chunk selection.
        assertEquals(List.of(new SpawnRules.ChunkCoord(0, 0)),
                SpawnRules.chunksIntersecting(0, 0, 15, 15, 256));
        // Crossing boundaries incl. negative coordinates.
        List<SpawnRules.ChunkCoord> chunks =
                SpawnRules.chunksIntersecting(-1, -1, 16, 16, 256);
        assertEquals(9, chunks.size());
        assertTrue(chunks.contains(new SpawnRules.ChunkCoord(-1, -1)));
        assertTrue(chunks.contains(new SpawnRules.ChunkCoord(1, 1)));
        // Exactly at cap is allowed; above cap refused (null).
        assertEquals(256, SpawnRules.chunksIntersecting(0, 0, 16 * 16 - 1, 16 * 16 - 1, 256).size());
        assertNull(SpawnRules.chunksIntersecting(0, 0, 16 * 17 - 1, 16 * 16 - 1, 256));
        // Reversed corners normalized.
        assertEquals(4, SpawnRules.chunksIntersecting(31, 31, 0, 0, 256).size());
    }

    @Test
    void proximityAndCaps() {
        assertFalse(SpawnRules.playerProximityOk(23.9 * 23.9));
        assertTrue(SpawnRules.playerProximityOk(24.0 * 24.0));
        assertTrue(SpawnRules.playerProximityOk(128.0 * 128.0));
        assertFalse(SpawnRules.playerProximityOk(129.0 * 129.0));
        assertFalse(SpawnRules.playerProximityOk(Double.MAX_VALUE));
        assertTrue(SpawnRules.capsOk(7, 31, 8, 32));
        assertFalse(SpawnRules.capsOk(8, 0, 8, 32));
        assertFalse(SpawnRules.capsOk(0, 32, 8, 32));
    }

    @Test
    void groupAndSizeRanges() {
        Random random = new Random(42);
        for (int i = 0; i < 1000; i++) {
            int group = SpawnRules.groupSize(random);
            assertTrue(group >= 1 && group <= 4);
            for (Difficulty difficulty : Difficulty.values()) {
                int size = SpawnRules.slimeSize(random, difficulty);
                assertTrue(size == 1 || size == 2 || size == 4);
            }
        }
    }

    @Test
    void engineEnvironmentGate() {
        assertTrue(SpawnRules.engineEnvironmentOk(
                World.Environment.NORMAL, Difficulty.NORMAL, 39));
        assertFalse(SpawnRules.engineEnvironmentOk(
                World.Environment.NORMAL, Difficulty.NORMAL, 40));
        assertFalse(SpawnRules.engineEnvironmentOk(
                World.Environment.NETHER, Difficulty.NORMAL, 10));
        assertFalse(SpawnRules.engineEnvironmentOk(
                World.Environment.NORMAL, Difficulty.PEACEFUL, 10));
    }

    @Test
    void invalidEngineConfigFallsBackWithWarnings() {
        SpawnRules.EngineConfig config = SpawnRules.EngineConfig.validate(
                true, 1, 2.0, 0, 99999, 0);
        assertEquals(SpawnRules.EngineConfig.DEFAULT_INTERVAL_TICKS, config.intervalTicks());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_PROBABILITY, config.attemptProbability());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_MAX_SLIMES, config.maxSlimesPerChunk());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_MAX_HOSTILES, config.maxHostilesPerChunk());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_MAX_CHUNKS_PER_PASS, config.maxChunksPerPass());
        assertEquals(5, config.warnings().size());

        SpawnRules.EngineConfig nan = SpawnRules.EngineConfig.validate(
                false, 100, Double.NaN, 8, 32, 16);
        assertEquals(SpawnRules.EngineConfig.DEFAULT_PROBABILITY, nan.attemptProbability());
        assertEquals(1, nan.warnings().size());

        SpawnRules.EngineConfig valid = SpawnRules.EngineConfig.validate(
                true, 200, 0.5, 4, 16, 32);
        assertTrue(valid.warnings().isEmpty());
        assertEquals(200, valid.intervalTicks());
        assertEquals(0.5, valid.attemptProbability());
        assertEquals(32, valid.maxChunksPerPass());
    }

    // ------------------------------------------------------------ R04 / T42

    @Test
    void worldSpawnRestrictionsOutrankChunkOn() {
        assertTrue(SpawnRules.engineWorldGateOk(true, true, -1, 1, true));
        assertTrue(SpawnRules.engineWorldGateOk(true, true, 70, 1, true));
        // doMobSpawning off / monsters disallowed / zero effective limit /
        // zero spawn interval / no eligible player: engine must not spawn.
        assertFalse(SpawnRules.engineWorldGateOk(false, true, -1, 1, true));
        assertFalse(SpawnRules.engineWorldGateOk(true, false, -1, 1, true));
        assertFalse(SpawnRules.engineWorldGateOk(true, true, 0, 1, true));
        assertFalse(SpawnRules.engineWorldGateOk(true, true, 70, 0, true));
        assertFalse(SpawnRules.engineWorldGateOk(true, true, -1, 1, false));
    }

    // ------------------------------------------------------------ R09

    @Test
    void worldSpawnLimitOverridesServerLimit() {
        // World override wins, including an explicit zero (the rc.2 bug:
        // only the server-wide limit was consulted).
        assertEquals(0, SpawnRules.effectiveSpawnLimit(0, 70));
        assertEquals(5, SpawnRules.effectiveSpawnLimit(5, 70));
        // Negative world value = no override, fall back to the server.
        assertEquals(70, SpawnRules.effectiveSpawnLimit(-1, 70));
        assertEquals(0, SpawnRules.effectiveSpawnLimit(-1, 0));
        assertEquals(-1, SpawnRules.effectiveSpawnLimit(-1, -1));
        // Same rule for the monster spawn interval.
        assertEquals(0L, SpawnRules.effectiveTicksPerSpawns(0, 1));
        assertEquals(20L, SpawnRules.effectiveTicksPerSpawns(20, 1));
        assertEquals(1L, SpawnRules.effectiveTicksPerSpawns(-1, 1));
        assertEquals(0L, SpawnRules.effectiveTicksPerSpawns(-1, 0));
        // End to end: world limit 0 blocks even with a permissive server,
        // and a world interval of 0 blocks even with a positive limit.
        assertFalse(SpawnRules.engineWorldGateOk(true, true,
                SpawnRules.effectiveSpawnLimit(0, 70),
                SpawnRules.effectiveTicksPerSpawns(-1, 1), true));
        assertFalse(SpawnRules.engineWorldGateOk(true, true,
                SpawnRules.effectiveSpawnLimit(-1, 70),
                SpawnRules.effectiveTicksPerSpawns(0, 1), true));
        assertTrue(SpawnRules.engineWorldGateOk(true, true,
                SpawnRules.effectiveSpawnLimit(-1, 70),
                SpawnRules.effectiveTicksPerSpawns(-1, 1), true));
    }

    // ------------------------------------------------------------ R10

    @Test
    void onChunksSortedFiltersAndOrdersForCache() {
        java.util.UUID worldA = java.util.UUID.fromString(
                "00000000-0000-0000-0000-000000000001");
        java.util.UUID worldB = java.util.UUID.fromString(
                "00000000-0000-0000-0000-000000000002");
        var off = new SlimeChunkOverride(worldA, "world", 0, 0,
                SlimeChunkOverride.Mode.OFF);
        var onB = new SlimeChunkOverride(worldB, "world2", -3, 5,
                SlimeChunkOverride.Mode.ON);
        var onA2 = new SlimeChunkOverride(worldA, "world", 2, -1,
                SlimeChunkOverride.Mode.ON);
        var onA1 = new SlimeChunkOverride(worldA, "world", 2, -4,
                SlimeChunkOverride.Mode.ON);
        var onA0 = new SlimeChunkOverride(worldA, "world", -1, 9,
                SlimeChunkOverride.Mode.ON);
        // OFF excluded; stable world/X/Z order regardless of input order.
        assertEquals(List.of(onA0, onA1, onA2, onB),
                SpawnRules.onChunksSorted(List.of(onB, off, onA2, onA0, onA1)));
        assertTrue(SpawnRules.onChunksSorted(List.of()).isEmpty());
        assertTrue(SpawnRules.onChunksSorted(List.of(off)).isEmpty());
        // Cached list is immutable so a pass can never mutate it.
        assertThrows(UnsupportedOperationException.class,
                () -> SpawnRules.onChunksSorted(List.of(onA0)).add(onB));
    }

    @Test
    void spectatorAndDeadPlayersDoNotCount() {
        assertTrue(SpawnRules.playerEligible(org.bukkit.GameMode.SURVIVAL, false));
        assertTrue(SpawnRules.playerEligible(org.bukkit.GameMode.ADVENTURE, false));
        assertTrue(SpawnRules.playerEligible(org.bukkit.GameMode.CREATIVE, false));
        assertFalse(SpawnRules.playerEligible(org.bukkit.GameMode.SPECTATOR, false));
        assertFalse(SpawnRules.playerEligible(org.bukkit.GameMode.SURVIVAL, true));
    }

    // ------------------------------------------------------------ R05 / T43

    @Test
    void slimeFootprintIsSizeAware() {
        assertEquals(0, SpawnRules.footprintRadius(1));
        assertEquals(1, SpawnRules.footprintRadius(2));
        assertEquals(1, SpawnRules.footprintRadius(4));
        // Open 3x3 with full clearance fits every size.
        for (int size : new int[]{1, 2, 4}) {
            assertTrue(SpawnRules.slimeFits(size, (dx, dz) -> true, (dx, dy, dz) -> true),
                    "size " + size);
        }
        // A side wall in the neighbouring column: size 1 still fits its
        // own column, size 2/4 must be refused (the rc.1 bug).
        var sideWall = (SpawnRules.TriPredicate) (dx, dy, dz) -> dx != 1;
        assertTrue(SpawnRules.slimeFits(1, (dx, dz) -> true, sideWall));
        assertFalse(SpawnRules.slimeFits(2, (dx, dz) -> true, sideWall));
        assertFalse(SpawnRules.slimeFits(4, (dx, dz) -> true, sideWall));
        // Missing floor under a footprint corner refuses large slimes.
        assertFalse(SpawnRules.slimeFits(4, (dx, dz) -> !(dx == 1 && dz == 1),
                (dx, dy, dz) -> true));
        assertTrue(SpawnRules.slimeFits(1, (dx, dz) -> !(dx == 1 && dz == 1),
                (dx, dy, dz) -> true));
        // Low ceiling: clearance height grows with size.
        var ceilingAt2 = (SpawnRules.TriPredicate) (dx, dy, dz) -> dy < 2;
        assertTrue(SpawnRules.slimeFits(1, (dx, dz) -> true, ceilingAt2));
        assertFalse(SpawnRules.slimeFits(2, (dx, dz) -> true, ceilingAt2));
        assertFalse(SpawnRules.slimeFits(4, (dx, dz) -> true, ceilingAt2));
    }

    @Test
    void spawnYRangeRespectsWorldHeightAndY40() {
        // Standard overworld -64..320.
        int[] range = SpawnRules.spawnYRange(-64, 320, 4);
        assertEquals(-63, range[0]);
        assertEquals(36, range[1]); // body (4 high) stays below Y=40
        assertEquals(38, SpawnRules.spawnYRange(-64, 320, 1)[1]);
        // Shallow world: max height binds instead of Y=40.
        assertEquals(16, SpawnRules.spawnYRange(0, 20, 4)[1]);
        // No room at all.
        assertNull(SpawnRules.spawnYRange(0, 3, 4));
        assertNull(SpawnRules.spawnYRange(50, 320, 1));
    }

    // ------------------------------------------------------------ R06 / T44

    @Test
    void slimesCountAsHostiles() {
        // Paper 1.21.1: Slime implements Enemy but not Monster — the rc.1
        // instanceof Monster count missed slimes entirely.
        assertTrue(org.bukkit.entity.Enemy.class.isAssignableFrom(
                org.bukkit.entity.Slime.class));
        assertFalse(org.bukkit.entity.Monster.class.isAssignableFrom(
                org.bukkit.entity.Slime.class));
        Object slime = java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{org.bukkit.entity.Slime.class},
                (proxy, method, args) -> null);
        assertTrue(SpawnRules.countsAsHostile((org.bukkit.entity.Entity) slime));
        Object pig = java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{org.bukkit.entity.Pig.class},
                (proxy, method, args) -> null);
        assertFalse(SpawnRules.countsAsHostile((org.bukkit.entity.Entity) pig));
        assertFalse(SpawnRules.countsAsHostile(null));
    }

    @Test
    void groupSpawnNeverExceedsEitherCap() {
        // Plenty of room.
        assertEquals(4, SpawnRules.groupSpawnAllowance(4, 0, 0, 8, 32));
        // Hostile cap nearly full: group truncated by hostiles, not slimes.
        assertEquals(1, SpawnRules.groupSpawnAllowance(4, 0, 31, 8, 32));
        assertEquals(0, SpawnRules.groupSpawnAllowance(4, 0, 32, 8, 32));
        // Slime cap binds first.
        assertEquals(2, SpawnRules.groupSpawnAllowance(4, 6, 0, 8, 32));
        assertEquals(0, SpawnRules.groupSpawnAllowance(4, 8, 0, 8, 32));
        // Already over a cap (e.g. vanilla spawns): no allowance, no negative.
        assertEquals(0, SpawnRules.groupSpawnAllowance(4, 20, 40, 8, 32));
    }

    // ------------------------------------------------------- R07 / T45, T46

    @Test
    void chunkWindowBoundsWorkAndRotatesFairly() {
        // 1000 ON chunks, limit 16: every pass bounded, all covered over
        // successive passes, no index repeated within a pass.
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        int cursor = 0;
        for (int pass = 0; pass < 100; pass++) {
            SpawnRules.ChunkWindow window = SpawnRules.chunkWindow(1000, cursor, 16);
            assertEquals(16, window.indices().size());
            assertEquals(16, new java.util.HashSet<>(window.indices()).size());
            seen.addAll(window.indices());
            cursor = window.nextCursor();
        }
        assertEquals(1000, seen.size());
        // Wrap-around at the tail.
        SpawnRules.ChunkWindow tail = SpawnRules.chunkWindow(10, 8, 4);
        assertEquals(List.of(8, 9, 0, 1), tail.indices());
        assertEquals(2, tail.nextCursor());
        // Fewer chunks than the limit: all of them, cursor back to start.
        SpawnRules.ChunkWindow small = SpawnRules.chunkWindow(3, 0, 16);
        assertEquals(List.of(0, 1, 2), small.indices());
        assertEquals(0, small.nextCursor());
        // Stale cursor after the list shrank is normalized, not fatal.
        assertEquals(List.of(1, 2), SpawnRules.chunkWindow(3, 100, 2).indices());
        // Empty list / zero limit.
        assertTrue(SpawnRules.chunkWindow(0, 5, 16).indices().isEmpty());
        assertTrue(SpawnRules.chunkWindow(5, 0, 0).indices().isEmpty());
    }

    // ------------------------------------------------------------ R08 coords

    @Test
    void chunkCoordRangeSharedByRegistrationAndLoad() {
        assertTrue(SlimeChunkOverride.isValidChunkCoord(0, 0));
        assertTrue(SlimeChunkOverride.isValidChunkCoord(
                SlimeChunkOverride.MAX_CHUNK_COORD, -SlimeChunkOverride.MAX_CHUNK_COORD));
        assertFalse(SlimeChunkOverride.isValidChunkCoord(
                SlimeChunkOverride.MAX_CHUNK_COORD + 1, 0));
        assertFalse(SlimeChunkOverride.isValidChunkCoord(
                0, -SlimeChunkOverride.MAX_CHUNK_COORD - 1));
        assertFalse(SlimeChunkOverride.isValidChunkCoord(Integer.MIN_VALUE, 0));
    }
}
