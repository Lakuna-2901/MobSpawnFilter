package dev.lakuna.mobspawnfilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
                true, 1, 2.0, 0, 99999);
        assertEquals(SpawnRules.EngineConfig.DEFAULT_INTERVAL_TICKS, config.intervalTicks());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_PROBABILITY, config.attemptProbability());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_MAX_SLIMES, config.maxSlimesPerChunk());
        assertEquals(SpawnRules.EngineConfig.DEFAULT_MAX_HOSTILES, config.maxHostilesPerChunk());
        assertEquals(4, config.warnings().size());

        SpawnRules.EngineConfig nan = SpawnRules.EngineConfig.validate(
                false, 100, Double.NaN, 8, 32);
        assertEquals(SpawnRules.EngineConfig.DEFAULT_PROBABILITY, nan.attemptProbability());
        assertEquals(1, nan.warnings().size());

        SpawnRules.EngineConfig valid = SpawnRules.EngineConfig.validate(
                true, 200, 0.5, 4, 16);
        assertTrue(valid.warnings().isEmpty());
        assertEquals(200, valid.intervalTicks());
        assertEquals(0.5, valid.attemptProbability());
    }
}
