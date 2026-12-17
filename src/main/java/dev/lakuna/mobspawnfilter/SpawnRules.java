package dev.lakuna.mobspawnfilter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * Pure decision logic for spawn filtering and the slime-chunk ON engine,
 * separated so precedence / caps / config validation can be unit tested
 * without a server.
 *
 * Precedence (documented): server/world spawn restrictions &gt; zone block
 * &gt; chunk OFF &gt; chunk ON &gt; vanilla.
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

    /**
     * R09: effective per-world monster spawn limit. Paper reports a
     * negative world limit when the world has no override of its own, in
     * which case the server-wide limit applies. A world override of zero
     * is a real restriction and must not fall back.
     */
    static int effectiveSpawnLimit(int worldLimit, int serverLimit) {
        return worldLimit >= 0 ? worldLimit : serverLimit;
    }

    /**
     * R09: effective monster spawn interval (ticks-per monster-spawns).
     * Same fallback rule as {@link #effectiveSpawnLimit}: a negative
     * world value means "use the server setting", zero is an explicit
     * world/server choice that stops monster spawning.
     */
    static long effectiveTicksPerSpawns(long worldTicks, long serverTicks) {
        return worldTicks >= 0 ? worldTicks : serverTicks;
    }

    /**
     * R04/R09: server/world-wide spawn restrictions outrank chunk ON. The
     * engine must not spawn when mob spawning is switched off for the
     * world (doMobSpawning gamerule or monsters disallowed), when the
     * effective (world-first, server-fallback) monster spawn limit is
     * zero, when the effective monster spawn interval is zero, or when
     * no eligible player is present in the world at all. This is a gate,
     * not a vanilla mob-cap reproduction.
     */
    static boolean engineWorldGateOk(boolean doMobSpawning, boolean allowMonsters,
                                     int effectiveMonsterSpawnLimit,
                                     long effectiveTicksPerMonsterSpawns,
                                     boolean hasEligiblePlayer) {
        return doMobSpawning && allowMonsters
                && effectiveMonsterSpawnLimit != 0
                && effectiveTicksPerMonsterSpawns != 0
                && hasEligiblePlayer;
    }

    /**
     * R04: a player counts for engine proximity only while alive and not
     * spectating. Spectator-only presence must never trigger spawns.
     */
    static boolean playerEligible(GameMode gameMode, boolean dead) {
        return !dead && gameMode != GameMode.SPECTATOR;
    }

    /**
     * R06: hostile-mob classification for the per-chunk cap. Paper 1.21.1
     * slimes implement {@link Enemy} (via Mob) but not Monster, so an
     * {@code instanceof Monster} count misses them entirely.
     */
    static boolean countsAsHostile(Entity entity) {
        return entity instanceof Enemy;
    }

    /**
     * R05: horizontal clearance radius in blocks for a slime of the given
     * size, conservatively. A size-1 slime (0.52 blocks wide) fits its
     * own column; size 2 (1.04) and size 4 (2.08) cross into neighbouring
     * columns when centred, so the full 3x3 footprint must be clear.
     */
    static int footprintRadius(int slimeSize) {
        return slimeSize <= 1 ? 0 : 1;
    }

    /** R05: vertical clearance in blocks above the floor for a slime size. */
    static int clearanceHeight(int slimeSize) {
        return switch (slimeSize) {
            case 1 -> 2;
            case 2 -> 3;
            default -> 4; // size 4 is 2.08 blocks tall; keep a block of slack
        };
    }

    /**
     * R05: whether a candidate column can hold a slime of this size.
     * {@code solidFloor(dx, dz)} reports a solid, non-liquid floor block at
     * the footprint offset; {@code passable(dx, dy, dz)} reports a
     * passable, non-liquid block at the offset above the floor. Every
     * footprint column needs floor support and full clearance, so a large
     * slime can never be placed overlapping a side wall.
     */
    static boolean slimeFits(int slimeSize,
                             java.util.function.BiPredicate<Integer, Integer> solidFloor,
                             TriPredicate passable) {
        int radius = footprintRadius(slimeSize);
        int height = clearanceHeight(slimeSize);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (!solidFloor.test(dx, dz)) {
                    return false;
                }
                for (int dy = 0; dy < height; dy++) {
                    if (!passable.test(dx, dy, dz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @FunctionalInterface
    interface TriPredicate {
        boolean test(int dx, int dy, int dz);
    }

    /**
     * R05/R07: Y search bounds for engine spawn candidates. The floor of
     * the candidate sits at {@code y - 1} and the slime occupies
     * {@code y .. y + clearance - 1}; the whole body must stay below Y=40
     * and inside the world's height range. Returns {minY, maxY} inclusive,
     * or null when no Y can satisfy the bounds.
     */
    static int[] spawnYRange(int worldMinHeight, int worldMaxHeight, int slimeSize) {
        int minY = worldMinHeight + 1;
        int maxY = Math.min(40 - clearanceHeight(slimeSize), worldMaxHeight - clearanceHeight(slimeSize));
        if (maxY < minY) {
            return null;
        }
        return new int[]{minY, maxY};
    }

    /**
     * R06: how many of a group may actually spawn given both caps. Each
     * spawned slime consumes one slime slot and one hostile slot, so the
     * group is truncated by whichever cap runs out first — a group must
     * never push either count past its cap.
     */
    static int groupSpawnAllowance(int groupSize, int slimesInChunk, int hostilesInChunk,
                                   int maxSlimesPerChunk, int maxHostilesPerChunk) {
        int bySlimes = maxSlimesPerChunk - slimesInChunk;
        int byHostiles = maxHostilesPerChunk - hostilesInChunk;
        return Math.max(0, Math.min(groupSize, Math.min(bySlimes, byHostiles)));
    }

    /**
     * R10: the ON-chunk list the engine rotates through, in a stable
     * order. Built once per state change (commit / successful reload /
     * engine start) and cached by the engine, so a pass never rescans or
     * re-sorts every override. The returned list is immutable.
     */
    static List<SlimeChunkOverride> onChunksSorted(Collection<SlimeChunkOverride> overrides) {
        List<SlimeChunkOverride> on = new ArrayList<>();
        for (SlimeChunkOverride override : overrides) {
            if (override.mode() == SlimeChunkOverride.Mode.ON) {
                on.add(override);
            }
        }
        on.sort(Comparator.comparing((SlimeChunkOverride o) -> o.worldUuid().toString())
                .thenComparingInt(SlimeChunkOverride::chunkX)
                .thenComparingInt(SlimeChunkOverride::chunkZ));
        return List.copyOf(on);
    }

    /** One rotating slice of ON chunks for a single engine pass (R07). */
    record ChunkWindow(List<Integer> indices, int nextCursor) {
    }

    /**
     * R07: at most {@code limit} indices starting at {@code cursor},
     * wrapping around, so one engine pass examines a bounded number of ON
     * chunks and successive passes rotate through all of them without
     * starving the tail. {@code cursor} may be stale (list shrank); it is
     * normalized modulo the current size.
     */
    static ChunkWindow chunkWindow(int total, int cursor, int limit) {
        if (total <= 0 || limit <= 0) {
            return new ChunkWindow(List.of(), 0);
        }
        int start = Math.floorMod(cursor, total);
        int count = Math.min(limit, total);
        List<Integer> indices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            indices.add((start + i) % total);
        }
        return new ChunkWindow(List.copyOf(indices), (start + count) % total);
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
                        int maxSlimesPerChunk, int maxHostilesPerChunk, int maxChunksPerPass,
                        List<String> warnings) {

        static final boolean DEFAULT_ENABLED = true;
        static final int DEFAULT_INTERVAL_TICKS = 100;
        static final double DEFAULT_PROBABILITY = 0.35;
        static final int DEFAULT_MAX_SLIMES = 8;
        static final int DEFAULT_MAX_HOSTILES = 32;
        /** R07: bounded work per engine pass, rotating through ON chunks. */
        static final int DEFAULT_MAX_CHUNKS_PER_PASS = 16;

        static EngineConfig validate(boolean enabled, int intervalTicks, double probability,
                                     int maxSlimes, int maxHostiles, int maxChunksPerPass) {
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
            if (maxChunksPerPass < 1 || maxChunksPerPass > 256) {
                warnings.add("slime-chunk-engine.max-chunks-per-pass=" + maxChunksPerPass
                        + " out of range 1..256; using " + DEFAULT_MAX_CHUNKS_PER_PASS);
                maxChunksPerPass = DEFAULT_MAX_CHUNKS_PER_PASS;
            }
            return new EngineConfig(enabled, intervalTicks, probability,
                    maxSlimes, maxHostiles, maxChunksPerPass, List.copyOf(warnings));
        }
    }

    /** Environment/difficulty/Y gate for ON-engine attempts. */
    static boolean engineEnvironmentOk(World.Environment environment, Difficulty difficulty, int y) {
        return environment == World.Environment.NORMAL
                && difficulty != Difficulty.PEACEFUL
                && y < 40;
    }
}
