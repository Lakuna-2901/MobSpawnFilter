package dev.lakuna.mobspawnfilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.bukkit.Difficulty;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * Pure decision logic for spawn filtering and the slime-chunk ON engine,
 * separated so precedence / caps / config validation can be unit tested
 * without a server.
 *
 * Precedence (documented): zone block &gt; chunk OFF &gt; chunk ON &gt; vanilla.
 */
final class SpawnRules {

    private SpawnRules() {
    }

    /**
     * Whether a spawn event must be cancelled.
     *
     * Only NATURAL spawns are ever cancelled. A zone blocks the mob if any
     * containing zone lists it (caller computes {@code zoneBlocks} across
     * all containing zones). Chunk OFF additionally cancels natural slimes.
     */
    static boolean shouldCancel(CreatureSpawnEvent.SpawnReason reason, EntityType type,
                                boolean zoneBlocks, SlimeChunkOverride.Mode overrideMode) {
        if (reason != CreatureSpawnEvent.SpawnReason.NATURAL) {
            return false;
        }
        if (zoneBlocks) {
            return true;
        }
        return type == EntityType.SLIME && overrideMode == SlimeChunkOverride.Mode.OFF;
    }

    /**
     * Whether the ON engine may spawn a slime at a location, given the
     * zone verdict. Zone block wins over chunk ON.
     */
    static boolean engineMaySpawn(boolean zoneBlocksSlime) {
        return !zoneBlocksSlime;
    }

    /** Chunk coordinates intersecting a block cuboid, capped. */
    record ChunkCoord(int x, int z) {
    }

    static final int MAX_BULK_CHUNKS = 256;

    /**
     * All chunks intersecting the inclusive block rectangle, or null if
     * that would exceed {@code cap} chunks (caller refuses with a message).
     */
    static List<ChunkCoord> chunksIntersecting(int minBlockX, int minBlockZ,
                                               int maxBlockX, int maxBlockZ, int cap) {
        int minCx = Math.floorDiv(Math.min(minBlockX, maxBlockX), 16);
        int maxCx = Math.floorDiv(Math.max(minBlockX, maxBlockX), 16);
        int minCz = Math.floorDiv(Math.min(minBlockZ, maxBlockZ), 16);
        int maxCz = Math.floorDiv(Math.max(minBlockZ, maxBlockZ), 16);
        long count = (long) (maxCx - minCx + 1) * (maxCz - minCz + 1);
        if (count > cap) {
            return null;
        }
        List<ChunkCoord> result = new ArrayList<>((int) count);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                result.add(new ChunkCoord(cx, cz));
            }
        }
        return result;
    }

    /** Vanilla-like player proximity: someone within 128, nobody within 24. */
    static boolean playerProximityOk(double nearestPlayerDistanceSquared) {
        return nearestPlayerDistanceSquared >= 24.0 * 24.0
                && nearestPlayerDistanceSquared <= 128.0 * 128.0;
    }

    /** Per-chunk caps for the ON engine (approximation of vanilla mob cap). */
    static boolean capsOk(int slimesInChunk, int hostilesInChunk,
                          int maxSlimesPerChunk, int maxHostilesPerChunk) {
        return slimesInChunk < maxSlimesPerChunk && hostilesInChunk < maxHostilesPerChunk;
    }

    /** Group size 1..4 like vanilla slime-chunk group spawns. */
    static int groupSize(Random random) {
        return 1 + random.nextInt(4);
    }

    /**
     * Slime size 1/2/4 with a difficulty-skewed distribution. This is an
     * approximation of vanilla's regional-difficulty sizing, not parity.
     */
    static int slimeSize(Random random, Difficulty difficulty) {
        double roll = random.nextDouble();
        return switch (difficulty) {
            case EASY -> roll < 0.5 ? 1 : (roll < 0.85 ? 2 : 4);
            case HARD -> roll < 0.2 ? 1 : (roll < 0.55 ? 2 : 4);
            default -> roll < 1.0 / 3 ? 1 : (roll < 2.0 / 3 ? 2 : 4);
        };
    }

    /** Validated ON-engine configuration; invalid values fall back to defaults. */
    record EngineConfig(boolean enabled, int intervalTicks, double attemptProbability,
                        int maxSlimesPerChunk, int maxHostilesPerChunk, List<String> warnings) {

        static final boolean DEFAULT_ENABLED = true;
        static final int DEFAULT_INTERVAL_TICKS = 100;
        static final double DEFAULT_PROBABILITY = 0.35;
        static final int DEFAULT_MAX_SLIMES = 8;
        static final int DEFAULT_MAX_HOSTILES = 32;

        static EngineConfig validate(boolean enabled, int intervalTicks, double probability,
                                     int maxSlimes, int maxHostiles) {
            List<String> warnings = new ArrayList<>();
            if (intervalTicks < 20 || intervalTicks > 20 * 60 * 10) {
                warnings.add("slime-chunk-engine.interval-ticks=" + intervalTicks
                        + " out of range 20..12000; using " + DEFAULT_INTERVAL_TICKS);
                intervalTicks = DEFAULT_INTERVAL_TICKS;
            }
            if (!(probability >= 0.0 && probability <= 1.0)) {
                warnings.add("slime-chunk-engine.attempt-probability=" + probability
                        + " out of range 0..1; using " + DEFAULT_PROBABILITY);
                probability = DEFAULT_PROBABILITY;
            }
            if (maxSlimes < 1 || maxSlimes > 128) {
                warnings.add("slime-chunk-engine.max-slimes-per-chunk=" + maxSlimes
                        + " out of range 1..128; using " + DEFAULT_MAX_SLIMES);
                maxSlimes = DEFAULT_MAX_SLIMES;
            }
            if (maxHostiles < 1 || maxHostiles > 512) {
                warnings.add("slime-chunk-engine.max-hostiles-per-chunk=" + maxHostiles
                        + " out of range 1..512; using " + DEFAULT_MAX_HOSTILES);
                maxHostiles = DEFAULT_MAX_HOSTILES;
            }
            return new EngineConfig(enabled, intervalTicks, probability,
                    maxSlimes, maxHostiles, List.copyOf(warnings));
        }
    }

    /** Environment/difficulty/Y gate for ON-engine attempts. */
    static boolean engineEnvironmentOk(World.Environment environment, Difficulty difficulty, int y) {
        return environment == World.Environment.NORMAL
                && difficulty != Difficulty.PEACEFUL
                && y < 40;
    }
}
