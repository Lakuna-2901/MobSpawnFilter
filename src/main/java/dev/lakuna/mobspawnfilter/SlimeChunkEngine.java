package dev.lakuna.mobspawnfilter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Chunk;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

/**
 * Slime-chunk ON emulation engine (extracted from the plugin class, N13).
 *
 * A Paper plugin cannot rewrite vanilla's seed-based slime-chunk
 * determination, so ON chunks get plugin-driven spawn attempts mimicking
 * vanilla slime-chunk rules. This is an approximation, not vanilla
 * mob-cap parity; see README.
 *
 * Precedence: server/world spawn restrictions (R04) &gt; zone SLIME block
 * &gt; chunk OFF &gt; chunk ON (this engine) &gt; vanilla.
 *
 * Work per pass is bounded (R07): at most
 * {@code max-chunks-per-pass} ON chunks are examined, rotating through
 * the full list across passes. Unloaded chunks and chunks whose entities
 * are not loaded are skipped without loading anything. The ON list is
 * cached (R10) and rebuilt only when the override state changes
 * (commit, successful reload, engine start), never per pass.
 */
final class SlimeChunkEngine {

    private final MobSpawnFilterPlugin plugin;
    private final Random random = new Random();
    private SpawnRules.EngineConfig config;
    private BukkitTask task;
    /** Rotating start index into the sorted ON-chunk list (R07). */
    private int cursor;
    /** Cached sorted ON chunks (R10); see {@link #refreshOnChunks()}. */
    private List<SlimeChunkOverride> onChunks = List.of();

    SlimeChunkEngine(MobSpawnFilterPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * R10: rebuilds the cached ON list from live state. Called by the
     * plugin after every successful commit, on successful reload (via
     * {@link #start}), and at engine start. A failed reload keeps the
     * previous live state, so the cache stays correct without a rebuild.
     */
    void refreshOnChunks() {
        onChunks = SpawnRules.onChunksSorted(plugin.manager().overrides().values());
        if (cursor >= onChunks.size()) {
            cursor = 0;
        }
    }

    /** (Re)starts the repeating task, or stops it when disabled. */
    void start(SpawnRules.EngineConfig newConfig) {
        stop();
        config = newConfig;
        cursor = 0;
        refreshOnChunks();
        if (!config.enabled()) {
            return;
        }
        task = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, config.intervalTicks(), config.intervalTicks());
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    boolean running() {
        return task != null;
    }

    /** Per-world gate result for one pass: eligible players, or null = skip world. */
    private record WorldGate(List<Location> eligiblePlayers) {
    }

    /**
     * One emulation pass over a bounded rotating window of ON chunks.
     * Loaded chunks only, never force-loads chunks or entities.
     */
    void tick() {
        // R10: use the cached ON list; no per-pass scan or sort.
        if (onChunks.isEmpty()) {
            cursor = 0;
            return;
        }
        SpawnRules.ChunkWindow window =
                SpawnRules.chunkWindow(onChunks.size(), cursor, config.maxChunksPerPass());
        cursor = window.nextCursor();

        // R10: cache both verdicts per world for this pass. Optional
        // empty = world excluded; a plain null value would not be stored
        // by computeIfAbsent and the gate would be recomputed per chunk.
        Map<UUID, Optional<WorldGate>> gates = new HashMap<>();
        for (int index : window.indices()) {
            SlimeChunkOverride override = onChunks.get(index);
            World world = plugin.getServer().getWorld(override.worldUuid());
            if (world == null) {
                continue;
            }
            Optional<WorldGate> gate = gates.computeIfAbsent(override.worldUuid(),
                    id -> Optional.ofNullable(worldGate(world)));
            if (gate.isEmpty()) {
                continue; // R04/R07: world excluded for this whole pass
            }
            processChunk(world, override, gate.get());
        }
    }

    /**
     * R04/R09 world gate, computed once per world per pass. Returns null
     * when the world must not receive engine spawns at all: wrong
     * environment, Peaceful, doMobSpawning off, monsters disallowed,
     * effective monster spawn limit zero, effective monster spawn
     * interval zero, or no eligible (alive, non-spectator) player
     * present. Limit and interval are world-first
     * ({@code world.getSpawnLimit(SpawnCategory.MONSTER)} /
     * {@code world.getTicksPerSpawns(SpawnCategory.MONSTER)}) with the
     * server-wide setting as fallback when the world has no override.
     */
    private WorldGate worldGate(World world) {
        if (world.getEnvironment() != World.Environment.NORMAL
                || world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL) {
            return null;
        }
        List<Location> eligible = new ArrayList<>();
        for (Player player : world.getPlayers()) {
            if (SpawnRules.playerEligible(player.getGameMode(), player.isDead())) {
                eligible.add(player.getLocation());
            }
        }
        boolean doMobSpawning = Boolean.TRUE.equals(
                world.getGameRuleValue(GameRule.DO_MOB_SPAWNING));
        int monsterLimit = SpawnRules.effectiveSpawnLimit(
                world.getSpawnLimit(SpawnCategory.MONSTER),
                plugin.getServer().getSpawnLimit(SpawnCategory.MONSTER));
        long ticksPerMonsterSpawns = SpawnRules.effectiveTicksPerSpawns(
                world.getTicksPerSpawns(SpawnCategory.MONSTER),
                plugin.getServer().getTicksPerSpawns(SpawnCategory.MONSTER));
        if (!SpawnRules.engineWorldGateOk(doMobSpawning, world.getAllowMonsters(),
                monsterLimit, ticksPerMonsterSpawns, !eligible.isEmpty())) {
            return null;
        }
        return new WorldGate(eligible);
    }

    private void processChunk(World world, SlimeChunkOverride override, WorldGate gate) {
        if (!world.isChunkLoaded(override.chunkX(), override.chunkZ())) {
            return;
        }
        Chunk chunk = world.getChunkAt(override.chunkX(), override.chunkZ());
        if (!chunk.isLoaded() || !chunk.isEntitiesLoaded()) {
            return; // R07: never load entities just to count them
        }
        if (chunk.isSlimeChunk()) {
            return; // vanilla already spawns here; don't double up
        }
        if (random.nextDouble() >= config.attemptProbability()) {
            return;
        }
        int slimes = 0;
        int hostiles = 0;
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Slime) {
                slimes++;
            }
            if (SpawnRules.countsAsHostile(entity)) {
                hostiles++; // R06: Enemy includes slimes; Monster did not
            }
        }
        if (!SpawnRules.capsOk(slimes, hostiles,
                config.maxSlimesPerChunk(), config.maxHostilesPerChunk())) {
            return;
        }
        int group = SpawnRules.groupSize(random);
        int allowance = SpawnRules.groupSpawnAllowance(group, slimes, hostiles,
                config.maxSlimesPerChunk(), config.maxHostilesPerChunk());
        for (int i = 0; i < allowance; i++) {
            // R06: re-check both caps before every single spawn.
            if (!SpawnRules.capsOk(slimes, hostiles,
                    config.maxSlimesPerChunk(), config.maxHostilesPerChunk())) {
                break;
            }
            int size = SpawnRules.slimeSize(random, world.getDifficulty());
            // R05: each group member gets its own dispersed candidate,
            // validated for its own size; failures skip that member.
            Location spawn = findSpawnLocation(world, override, size);
            if (spawn == null || !candidateOk(world, spawn, gate)) {
                continue;
            }
            Slime spawned = world.spawn(spawn, Slime.class,
                    CreatureSpawnEvent.SpawnReason.CUSTOM,
                    slime -> slime.setSize(size));
            // Only a spawn that actually entered the world consumes cap
            // slots; a cancelled/invalid entity must not count.
            if (spawned != null && spawned.isValid()) {
                slimes++;
                hostiles++;
            }
        }
    }

    /** Per-candidate checks: height/biome, world border, proximity, zone. */
    private boolean candidateOk(World world, Location spawn, WorldGate gate) {
        if (!SpawnRules.engineEnvironmentOk(world.getEnvironment(), world.getDifficulty(),
                spawn.getBlockY())) {
            return false;
        }
        Biome biome = spawn.getBlock().getBiome();
        if (biome == Biome.MUSHROOM_FIELDS || biome == Biome.DEEP_DARK) {
            return false;
        }
        if (!world.getWorldBorder().isInside(spawn)) {
            return false; // R04: never spawn outside the world border
        }
        double nearest = Double.MAX_VALUE;
        for (Location playerLoc : gate.eligiblePlayers()) {
            nearest = Math.min(nearest, playerLoc.distanceSquared(spawn));
        }
        if (!SpawnRules.playerProximityOk(nearest)) {
            return false;
        }
        // Zone block wins over chunk ON, checked per candidate (R05).
        return SpawnRules.engineMaySpawn(plugin.zoneBlocksAt(spawn, EntityType.SLIME));
    }

    /**
     * Random spawnable spot in the chunk for a slime of this size, or
     * null. The footprint stays inside the chunk (centre column inset by
     * the footprint radius) so neighbouring chunks are never touched, and
     * the Y search is bounded by the world height range and Y&lt;40 (R05).
     */
    private Location findSpawnLocation(World world, SlimeChunkOverride override, int size) {
        int[] yRange = SpawnRules.spawnYRange(world.getMinHeight(), world.getMaxHeight(), size);
        if (yRange == null) {
            return null;
        }
        int radius = SpawnRules.footprintRadius(size);
        int baseX = override.chunkX() * 16;
        int baseZ = override.chunkZ() * 16;
        int span = 16 - 2 * radius;
        for (int attempt = 0; attempt < 12; attempt++) {
            int x = baseX + radius + random.nextInt(span);
            int z = baseZ + radius + random.nextInt(span);
            int startY = yRange[0] + random.nextInt(yRange[1] - yRange[0] + 1);
            for (int y = startY; y >= yRange[0]; y--) {
                final int fy = y;
                boolean fits = SpawnRules.slimeFits(size,
                        (dx, dz) -> {
                            Block floor = world.getBlockAt(x + dx, fy - 1, z + dz);
                            return floor.getType().isSolid() && !floor.isLiquid();
                        },
                        (dx, dy, dz) -> {
                            Block above = world.getBlockAt(x + dx, fy + dy, z + dz);
                            return above.isPassable() && !above.isLiquid();
                        });
                if (fits) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
                Block centreFloor = world.getBlockAt(x, y - 1, z);
                Block centre = world.getBlockAt(x, y, z);
                if (centreFloor.getType().isSolid() && centre.isPassable()) {
                    break; // a floor surface that doesn't fit this size; new column
                }
            }
        }
        return null;
    }
}
