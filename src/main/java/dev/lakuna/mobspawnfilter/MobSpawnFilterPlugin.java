package dev.lakuna.mobspawnfilter;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

/**
 * MobSpawnFilter: suppress natural spawns of chosen mob types inside named
 * cuboid zones, plus per-chunk slime-chunk overrides (ON/OFF).
 *
 * Deliberately does nothing else: no block protection, no entry rules, no
 * effect on spawners, spawn eggs, /summon, breeding, or mob splitting.
 * Zones are selected with WorldEdit when available, or with built-in
 * pos1/pos2 corners otherwise.
 *
 * Slime-chunk ON is an emulation: a Paper plugin cannot rewrite vanilla's
 * seed-based slime-chunk determination, so ON chunks get plugin-driven
 * spawn attempts mimicking vanilla rules (see README). Precedence:
 * zone block &gt; chunk OFF &gt; chunk ON &gt; vanilla.
 */
public final class MobSpawnFilterPlugin extends JavaPlugin implements Listener, TabCompleter {

    private static final String PERMISSION = "mobspawnfilter.admin";
    private static final String PREFIX = "[MobSpawnFilter] ";
    private static final List<String> SUBCOMMANDS = List.of(
            "help", "create", "list", "info", "remove", "redefine", "show",
            "pos1", "pos2", "check", "reload", "mob", "chunk");
    private static final List<String> MOB_SUBCOMMANDS = List.of("add", "remove", "list");
    private static final List<String> CHUNK_SUBCOMMANDS = List.of("on", "off", "auto", "info", "list");

    private ZoneManager manager;
    /** Bound zones grouped by world UUID for spawn checks. */
    private final Map<UUID, List<Zone>> zonesByWorld = new HashMap<>();
    /** Fallback selection corners per player: [pos1, pos2], either may be null. */
    private final Map<UUID, Corner[]> corners = new HashMap<>();
    /** At most one show task per player. */
    private final Map<UUID, ShowTask> showTasks = new HashMap<>();
    private BukkitTask engineTask;
    private SpawnRules.EngineConfig engineConfig;
    private final Random random = new Random();

    private record Corner(UUID worldUuid, String worldName, int x, int y, int z) {
    }

    private record ShowTask(String zoneKey, BukkitTask task) {
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        ZoneStore.LoadResult loaded;
        try {
            loaded = ZoneStore.load(zonesFile());
        } catch (ZoneStore.ZoneStoreException e) {
            // Fail safe: starting empty would let the next save overwrite
            // the (possibly recoverable) original zones.yml.
            getLogger().log(Level.SEVERE, "zones.yml could not be loaded; disabling MobSpawnFilter "
                    + "to avoid overwriting it. Fix or remove the file and restart. Cause: "
                    + e.getMessage(), e);
            var command = getCommand("mobspawnfilter");
            if (command != null) {
                getServer().getCommandMap().getKnownCommands().values().removeIf(c -> c == command);
                command.unregister(getServer().getCommandMap());
            }
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        manager = new ZoneManager(zonesFile(), loaded.state());
        boolean deferred = manager.initialize(loaded, loadedWorldRefs());
        if (deferred) {
            getLogger().warning("Could not persist legacy migration / world-UUID binding to "
                    + "zones.yml; zones stay unbound until a save succeeds (see R03).");
        }
        rebuildIndex();
        getServer().getPluginManager().registerEvents(this, this);
        var command = getCommand("mobspawnfilter");
        if (command != null) {
            command.setExecutor(this);
            command.setTabCompleter(this);
        }
        startEngine();
        long unbound = manager.zones().values().stream().filter(z -> !z.isBound()).count();
        getLogger().info("Enabled with " + manager.zones().size() + " zone(s)"
                + (unbound > 0 ? " (" + unbound + " unbound, waiting for their world to load)" : "")
                + " and " + manager.overrides().size() + " slime-chunk override(s)"
                + ". WorldEdit hook: "
                + (worldEditAvailable() ? "active" : "not available, using pos1/pos2 fallback")
                + ". Slime-chunk ON engine: " + (engineConfig.enabled() ? "enabled" : "disabled"));
    }

    @Override
    public void onDisable() {
        if (engineTask != null) {
            engineTask.cancel();
            engineTask = null;
        }
        cancelAllShowTasks();
        corners.clear();
    }

    private boolean worldEditAvailable() {
        Plugin worldEdit = getServer().getPluginManager().getPlugin("WorldEdit");
        return worldEdit != null && worldEdit.isEnabled();
    }

    private List<ZoneStore.WorldRef> loadedWorldRefs() {
        List<ZoneStore.WorldRef> loaded = new ArrayList<>();
        for (World world : getServer().getWorlds()) {
            loaded.add(new ZoneStore.WorldRef(world.getName(), world.getUID()));
        }
        return loaded;
    }

    // ------------------------------------------------------------------ spawns

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) {
            return;
        }
        Location loc = event.getLocation();
        if (loc.getWorld() == null) {
            return;
        }
        boolean zoneBlocks = zoneBlocksAt(loc, event.getEntityType());
        SlimeChunkOverride.Mode mode = null;
        if (event.getEntityType() == EntityType.SLIME) {
            SlimeChunkOverride override = overrideAt(loc);
            mode = override == null ? null : override.mode();
        }
        if (SpawnRules.shouldCancel(event.getSpawnReason(), event.getEntityType(), zoneBlocks, mode)) {
            event.setCancelled(true);
        }
    }

    /** True if any containing zone blocks this type (overlaps: any wins). */
    private boolean zoneBlocksAt(Location loc, EntityType type) {
        List<Zone> inWorld = zonesByWorld.get(loc.getWorld().getUID());
        if (inWorld == null) {
            return false;
        }
        for (Zone zone : inWorld) {
            if (zone.blocks(type)
                    && zone.contains(loc.getWorld().getUID(), loc.getX(), loc.getY(), loc.getZ())) {
                return true;
            }
        }
        return false;
    }

    private List<Zone> zonesAt(Location loc) {
        List<Zone> result = new ArrayList<>();
        if (loc.getWorld() == null) {
            return result;
        }
        List<Zone> inWorld = zonesByWorld.get(loc.getWorld().getUID());
        if (inWorld == null) {
            return result;
        }
        for (Zone zone : inWorld) {
            if (zone.contains(loc.getWorld().getUID(), loc.getX(), loc.getY(), loc.getZ())) {
                result.add(zone);
            }
        }
        return result;
    }

    private SlimeChunkOverride overrideAt(Location loc) {
        return manager.overrides().get(new SlimeChunkOverride.Key(
                loc.getWorld().getUID(),
                Math.floorDiv(loc.getBlockX(), 16),
                Math.floorDiv(loc.getBlockZ(), 16)));
    }

    // ------------------------------------------------------------------ slime-chunk ON engine

    private void startEngine() {
        engineConfig = SpawnRules.EngineConfig.validate(
                getConfig().getBoolean("slime-chunk-engine.enabled",
                        SpawnRules.EngineConfig.DEFAULT_ENABLED),
                getConfig().getInt("slime-chunk-engine.interval-ticks",
                        SpawnRules.EngineConfig.DEFAULT_INTERVAL_TICKS),
                getConfig().getDouble("slime-chunk-engine.attempt-probability",
                        SpawnRules.EngineConfig.DEFAULT_PROBABILITY),
                getConfig().getInt("slime-chunk-engine.max-slimes-per-chunk",
                        SpawnRules.EngineConfig.DEFAULT_MAX_SLIMES),
                getConfig().getInt("slime-chunk-engine.max-hostiles-per-chunk",
                        SpawnRules.EngineConfig.DEFAULT_MAX_HOSTILES));
        engineConfig.warnings().forEach(w -> getLogger().warning(w));
        if (engineTask != null) {
            engineTask.cancel();
            engineTask = null;
        }
        if (!engineConfig.enabled()) {
            return;
        }
        engineTask = new BukkitRunnable() {
            @Override
            public void run() {
                engineTick();
            }
        }.runTaskTimer(this, engineConfig.intervalTicks(), engineConfig.intervalTicks());
    }

    /**
     * One emulation pass over ON chunks. Loaded chunks only, never
     * force-loads. Approximates vanilla slime-chunk spawning; see README
     * for what is and is not vanilla parity.
     */
    private void engineTick() {
        for (SlimeChunkOverride override : manager.overrides().values()) {
            if (override.mode() != SlimeChunkOverride.Mode.ON) {
                continue;
            }
            World world = getServer().getWorld(override.worldUuid());
            if (world == null
                    || world.getEnvironment() != World.Environment.NORMAL
                    || world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL
                    || !world.isChunkLoaded(override.chunkX(), override.chunkZ())) {
                continue;
            }
            Chunk chunk = world.getChunkAt(override.chunkX(), override.chunkZ());
            if (chunk.isSlimeChunk()) {
                continue; // vanilla already spawns here; don't double up
            }
            if (random.nextDouble() >= engineConfig.attemptProbability()) {
                continue;
            }
            int slimes = 0;
            int hostiles = 0;
            for (Entity entity : chunk.getEntities()) {
                if (entity instanceof Slime) {
                    slimes++;
                }
                if (entity instanceof Monster) {
                    hostiles++;
                }
            }
            if (!SpawnRules.capsOk(slimes, hostiles,
                    engineConfig.maxSlimesPerChunk(), engineConfig.maxHostilesPerChunk())) {
                continue;
            }
            Location spawn = findSpawnLocation(world, override);
            if (spawn == null) {
                continue;
            }
            if (!SpawnRules.engineEnvironmentOk(world.getEnvironment(), world.getDifficulty(),
                    spawn.getBlockY())) {
                continue;
            }
            Biome biome = spawn.getBlock().getBiome();
            if (biome == Biome.MUSHROOM_FIELDS || biome == Biome.DEEP_DARK) {
                continue;
            }
            double nearest = Double.MAX_VALUE;
            for (Player player : world.getPlayers()) {
                nearest = Math.min(nearest, player.getLocation().distanceSquared(spawn));
            }
            if (!SpawnRules.playerProximityOk(nearest)) {
                continue;
            }
            if (!SpawnRules.engineMaySpawn(zoneBlocksAt(spawn, EntityType.SLIME))) {
                continue; // zone block wins over chunk ON
            }
            int group = SpawnRules.groupSize(random);
            for (int i = 0; i < group && slimes + i < engineConfig.maxSlimesPerChunk(); i++) {
                int size = SpawnRules.slimeSize(random, world.getDifficulty());
                world.spawn(spawn, Slime.class, CreatureSpawnEvent.SpawnReason.CUSTOM,
                        slime -> slime.setSize(size));
            }
        }
    }

    /** Random spawnable spot in the chunk below Y=40, or null. */
    private Location findSpawnLocation(World world, SlimeChunkOverride override) {
        int baseX = override.chunkX() * 16;
        int baseZ = override.chunkZ() * 16;
        for (int attempt = 0; attempt < 8; attempt++) {
            int x = baseX + random.nextInt(16);
            int z = baseZ + random.nextInt(16);
            int startY = world.getMinHeight() + random.nextInt(40 - world.getMinHeight());
            for (int y = Math.min(startY, 39); y > world.getMinHeight(); y--) {
                Block floor = world.getBlockAt(x, y - 1, z);
                if (!floor.getType().isSolid()) {
                    continue;
                }
                boolean headroom = true;
                for (int dy = 0; dy < 3; dy++) {
                    Block above = world.getBlockAt(x, y + dy, z);
                    if (!above.isPassable() || above.isLiquid()) {
                        headroom = false;
                        break;
                    }
                }
                if (headroom) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
                break; // solid floor but blocked above; try another column
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ world binding

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        switch (manager.reconcileAndPersist(loadedWorldRefs())) {
            case APPLIED -> rebuildIndex();
            case SAVE_FAILED -> getLogger().warning("Could not persist world-UUID binding to "
                    + "zones.yml; zones stay unbound until a save succeeds (R03).");
            case SUSPENDED -> getLogger().info("World-UUID binding skipped: writes are suspended "
                    + "after a failed reload (R01).");
            case UNCHANGED -> {
                // nothing to do
            }
        }
    }

    // ------------------------------------------------------------------ persistence

    private File zonesFile() {
        return new File(getDataFolder(), "zones.yml");
    }

    private void rebuildIndex() {
        zonesByWorld.clear();
        for (Zone zone : manager.zones().values()) {
            if (zone.isBound()) {
                zonesByWorld.computeIfAbsent(zone.worldUuid(), k -> new ArrayList<>()).add(zone);
            }
        }
    }

    private ZoneStore.State nextState() {
        return new ZoneStore.State(new LinkedHashMap<>(manager.zones()),
                new LinkedHashMap<>(manager.overrides()));
    }

    /**
     * Applies a state change transactionally. Refused while writes are
     * suspended (R01); rolled back on save failure (R02).
     */
    private boolean commitState(CommandSender sender, ZoneStore.State next, String action) {
        try {
            manager.commit(next);
        } catch (ZoneManager.WritesSuspendedException e) {
            sender.sendMessage(PREFIX + "Writes are suspended: the last reload failed and "
                    + "zones.yml on disk is being protected from overwrite. Fix zones.yml and "
                    + "run /msf reload successfully before making changes. No change was made.");
            return false;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not save zones.yml during " + action, e);
            sender.sendMessage(PREFIX + "Failed to save zones.yml; no change was made. "
                    + "See the server log for details.");
            return false;
        }
        rebuildIndex();
        return true;
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage(PREFIX + "You do not have permission (" + PERMISSION + ").");
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> sendHelp(sender);
            case "list" -> cmdList(sender);
            case "reload" -> cmdReload(sender);
            case "mob" -> cmdMob(sender, args);
            case "chunk" -> cmdChunk(sender, args);
            case "create", "redefine" -> {
                if (args.length < 2) {
                    sender.sendMessage("Usage: /msf " + sub + " <name>"
                            + (sub.equals("create") ? " [MOB...]" : ""));
                } else if (sender instanceof Player player) {
                    cmdCreateOrRedefine(player, args, sub.equals("redefine"));
                } else {
                    sender.sendMessage("Only players can " + sub + " zones (a selection is needed).");
                }
            }
            case "info", "remove", "show" -> {
                if (args.length < 2) {
                    sender.sendMessage("Usage: /msf " + sub + " <name>");
                } else {
                    Zone zone = manager.zones().get(args[1].toLowerCase(Locale.ROOT));
                    if (zone == null) {
                        sender.sendMessage(PREFIX + "No zone named '" + args[1] + "'.");
                    } else if (sub.equals("info")) {
                        sendInfo(sender, zone);
                    } else if (sub.equals("remove")) {
                        ZoneStore.State next = nextState();
                        next.zones().remove(zone.name().toLowerCase(Locale.ROOT));
                        if (commitState(sender, next, "remove")) {
                            cancelShowTasksFor(zone.name().toLowerCase(Locale.ROOT));
                            sender.sendMessage(PREFIX + "Removed zone '" + zone.name() + "'.");
                        }
                    } else if (sender instanceof Player player) {
                        showZone(player, zone);
                    } else {
                        sender.sendMessage("Only players can use /msf show.");
                    }
                }
            }
            case "pos1", "pos2" -> {
                if (sender instanceof Player player) {
                    cmdPos(player, sub);
                } else {
                    sender.sendMessage("Only players can set selection corners.");
                }
            }
            case "check" -> {
                if (sender instanceof Player player) {
                    cmdCheck(player);
                } else {
                    sender.sendMessage("Only players can use /msf check.");
                }
            }
            default -> {
                sender.sendMessage(PREFIX + "Unknown subcommand '" + args[0] + "'.");
                sendHelp(sender);
            }
        }
        return true;
    }

    private void cmdCheck(Player player) {
        Location loc = player.getLocation();
        Chunk chunk = loc.getChunk();
        boolean vanilla = chunk.isSlimeChunk();
        SlimeChunkOverride override = overrideAt(loc);
        String mode = override == null ? "AUTO (no override)" : override.mode().name();
        boolean effective = override != null
                ? override.mode() == SlimeChunkOverride.Mode.ON
                : vanilla;
        List<Zone> containing = zonesAt(loc);
        player.sendMessage(PREFIX + "Chunk " + chunk.getX() + ", " + chunk.getZ()
                + ": vanilla slime chunk: " + (vanilla ? "yes" : "no")
                + ", override: " + mode
                + ", effective slime chunk: " + (effective ? "yes" : "no") + ".");
        if (containing.isEmpty()) {
            player.sendMessage(PREFIX + "You are not inside any zone.");
        } else {
            for (Zone zone : containing) {
                player.sendMessage(PREFIX + "Inside zone '" + zone.name()
                        + "' blocking natural spawns of: " + mobList(zone) + ".");
            }
        }
    }

    private String mobList(Zone zone) {
        if (zone.blockedMobs().isEmpty()) {
            return "(none)";
        }
        return String.join(", ", zone.blockedMobs().stream().map(Enum::name).sorted().toList());
    }

    private void cmdMob(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("Usage: /msf mob <add|remove|list> <zone> [MOB]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!MOB_SUBCOMMANDS.contains(action) || args.length < 3) {
            sender.sendMessage("Usage: /msf mob <add|remove|list> <zone> [MOB]");
            return;
        }
        Zone zone = manager.zones().get(args[2].toLowerCase(Locale.ROOT));
        if (zone == null) {
            sender.sendMessage(PREFIX + "No zone named '" + args[2] + "'.");
            return;
        }
        if (action.equals("list")) {
            sender.sendMessage(PREFIX + "Zone '" + zone.name()
                    + "' blocks natural spawns of: " + mobList(zone) + ".");
            return;
        }
        if (args.length < 4) {
            sender.sendMessage("Usage: /msf mob " + action + " <zone> <MOB>");
            return;
        }
        Optional<EntityType> parsed = MobTypes.parse(args[3]);
        if (parsed.isEmpty()) {
            sender.sendMessage(PREFIX + "'" + args[3] + "' is not a known mob type. "
                    + "Use a living mob name such as SLIME, CREEPER, ZOMBIE.");
            return;
        }
        EntityType type = parsed.get();
        EnumSet<EntityType> blocked = zone.blockedMobs();
        if (action.equals("add")) {
            if (!blocked.add(type)) {
                sender.sendMessage(PREFIX + "Zone '" + zone.name() + "' already blocks " + type.name() + ".");
                return;
            }
        } else {
            if (!blocked.remove(type)) {
                sender.sendMessage(PREFIX + "Zone '" + zone.name() + "' does not block " + type.name() + ".");
                return;
            }
        }
        ZoneStore.State next = nextState();
        next.zones().put(zone.name().toLowerCase(Locale.ROOT), zone.withBlockedMobs(blocked));
        if (commitState(sender, next, "mob " + action)) {
            sender.sendMessage(PREFIX + "Zone '" + zone.name() + "' now blocks: "
                    + mobList(zone.withBlockedMobs(blocked)) + "."
                    + (blocked.isEmpty()
                            ? " Warning: it blocks nothing now (natural spawns are not filtered)."
                            : ""));
        }
    }

    private void cmdChunk(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("Usage: /msf chunk <on|off|auto|info|list>");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!CHUNK_SUBCOMMANDS.contains(action)) {
            sender.sendMessage("Usage: /msf chunk <on|off|auto|info|list>");
            return;
        }
        if (action.equals("list")) {
            if (manager.overrides().isEmpty()) {
                sender.sendMessage(PREFIX + "No slime-chunk overrides.");
                return;
            }
            sender.sendMessage(PREFIX + manager.overrides().size() + " slime-chunk override(s):");
            manager.overrides().values().stream()
                    .sorted((a, b) -> {
                        int c = a.worldName().compareToIgnoreCase(b.worldName());
                        if (c != 0) return c;
                        c = Integer.compare(a.chunkX(), b.chunkX());
                        return c != 0 ? c : Integer.compare(a.chunkZ(), b.chunkZ());
                    })
                    .forEach(o -> sender.sendMessage(" - " + o.worldName() + " chunk "
                            + o.chunkX() + ", " + o.chunkZ() + ": " + o.mode()));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /msf chunk " + action
                    + " (it applies to your chunk or WorldEdit selection). "
                    + "Console can use /msf chunk list.");
            return;
        }
        if (action.equals("info")) {
            Location loc = player.getLocation();
            Chunk chunk = loc.getChunk();
            SlimeChunkOverride override = overrideAt(loc);
            boolean vanilla = chunk.isSlimeChunk();
            boolean effective = override != null
                    ? override.mode() == SlimeChunkOverride.Mode.ON : vanilla;
            player.sendMessage(PREFIX + "Chunk " + chunk.getX() + ", " + chunk.getZ()
                    + " in " + loc.getWorld().getName()
                    + ": vanilla slime chunk: " + (vanilla ? "yes" : "no")
                    + ", override: " + (override == null ? "AUTO" : override.mode().name())
                    + ", effective: " + (effective ? "yes" : "no") + ".");
            return;
        }
        // on / off / auto: bulk via complete WE selection, else current chunk.
        List<SpawnRules.ChunkCoord> targets;
        String scope;
        if (worldEditAvailable()) {
            WorldEditHook.BoundsResult bounds;
            try {
                bounds = WorldEditHook.selectionBounds(player);
            } catch (LinkageError | RuntimeException e) {
                getLogger().log(Level.SEVERE, "WorldEdit selection lookup failed", e);
                player.sendMessage(PREFIX + "Could not read your WorldEdit selection "
                        + "(WorldEdit API error; see server log). No change was made.");
                return;
            }
            switch (bounds.status()) {
                case COMPLETE -> {
                    targets = SpawnRules.chunksIntersecting(bounds.minX(), bounds.minZ(),
                            bounds.maxX(), bounds.maxZ(), SpawnRules.MAX_BULK_CHUNKS);
                    if (targets == null) {
                        player.sendMessage(PREFIX + "Selection covers more than "
                                + SpawnRules.MAX_BULK_CHUNKS + " chunks; refusing. "
                                + "Select a smaller area. No change was made.");
                        return;
                    }
                    scope = targets.size() + " chunk(s) in your WorldEdit selection";
                }
                case INCOMPLETE -> {
                    player.sendMessage(PREFIX + "Your WorldEdit selection is incomplete. "
                            + "Finish it, or clear it with //sel to apply to your current chunk. "
                            + "No change was made.");
                    return;
                }
                case NON_CUBOID -> {
                    player.sendMessage(PREFIX + "Only cuboid selections are supported. "
                            + "Switch with //sel cuboid, or clear the selection with //sel. "
                            + "No change was made.");
                    return;
                }
                default -> {
                    targets = List.of(currentChunk(player));
                    scope = "your current chunk";
                }
            }
        } else {
            targets = List.of(currentChunk(player));
            scope = "your current chunk";
        }

        ZoneStore.State next = nextState();
        World world = player.getWorld();
        for (SpawnRules.ChunkCoord coord : targets) {
            SlimeChunkOverride.Key key =
                    new SlimeChunkOverride.Key(world.getUID(), coord.x(), coord.z());
            if (action.equals("auto")) {
                next.overrides().remove(key);
            } else {
                SlimeChunkOverride.Mode mode = action.equals("on")
                        ? SlimeChunkOverride.Mode.ON : SlimeChunkOverride.Mode.OFF;
                next.overrides().put(key, new SlimeChunkOverride(
                        world.getUID(), world.getName(), coord.x(), coord.z(), mode));
            }
        }
        if (commitState(player, next, "chunk " + action)) {
            player.sendMessage(PREFIX + "Slime-chunk override " + action.toUpperCase(Locale.ROOT)
                    + " applied to " + scope + " in " + world.getName() + "."
                    + (action.equals("on")
                            ? " Note: ON is emulated by plugin spawn attempts below Y=40 "
                                    + "(vanilla seed determination cannot be rewritten)."
                            : ""));
        }
    }

    private SpawnRules.ChunkCoord currentChunk(Player player) {
        Chunk chunk = player.getLocation().getChunk();
        return new SpawnRules.ChunkCoord(chunk.getX(), chunk.getZ());
    }

    private void cmdReload(CommandSender sender) {
        reloadConfig();
        ZoneManager.ReloadOutcome outcome = manager.reload(loadedWorldRefs());
        if (!outcome.success()) {
            getLogger().log(Level.SEVERE, "Reload failed; keeping current zones/overrides and "
                    + "suspending writes. Cause: " + outcome.error());
            sender.sendMessage(PREFIX + "Reload failed: zones.yml could not be loaded. "
                    + "Current zones (" + manager.zones().size() + ") and overrides ("
                    + manager.overrides().size() + ") were kept, the file was not modified, "
                    + "and writes are now suspended until a successful reload. "
                    + "See the server log for details.");
            return;
        }
        rebuildIndex();
        cancelAllShowTasks();
        startEngine();
        sender.sendMessage(PREFIX + "Reloaded. " + manager.zones().size() + " zone(s), "
                + manager.overrides().size() + " slime-chunk override(s) loaded."
                + (outcome.bindingDeferred()
                        ? " Note: world-UUID binding could not be persisted yet; "
                                + "affected zones stay unbound until a save succeeds."
                        : ""));
    }

    private void cmdPos(Player player, String sub) {
        int index = sub.equals("pos1") ? 0 : 1;
        Location loc = player.getLocation();
        Corner[] pair = corners.computeIfAbsent(player.getUniqueId(), k -> new Corner[2]);
        Corner other = pair[1 - index];
        boolean clearedOther = false;
        if (other != null && !other.worldUuid().equals(loc.getWorld().getUID())) {
            pair[1 - index] = null;
            clearedOther = true;
        }
        pair[index] = new Corner(loc.getWorld().getUID(), loc.getWorld().getName(),
                loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        player.sendMessage(PREFIX + sub + " set to "
                + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ()
                + " in " + loc.getWorld().getName() + "."
                + (clearedOther ? " The other corner was in a different world and was cleared." : ""));
    }

    private void cmdCreateOrRedefine(Player player, String[] args, boolean redefine) {
        String name = args[1];
        if (!Zone.isValidName(name)) {
            player.sendMessage(PREFIX + "Invalid name. Use 1-32 characters: letters, digits, _ or -.");
            return;
        }
        Zone existing = manager.zones().get(name.toLowerCase(Locale.ROOT));
        if (redefine && existing == null) {
            player.sendMessage(PREFIX + "No zone named '" + name + "' to redefine.");
            return;
        }
        if (!redefine && existing != null) {
            player.sendMessage(PREFIX + "Zone '" + existing.name()
                    + "' already exists. Use /msf redefine " + existing.name() + " to change it.");
            return;
        }

        EnumSet<EntityType> blocked;
        if (redefine) {
            if (args.length > 2) {
                player.sendMessage(PREFIX + "Redefine only changes the area; the blocked-mob list "
                        + "is kept. Use /msf mob add|remove to change it.");
                return;
            }
            blocked = existing.blockedMobs();
        } else if (args.length > 2) {
            blocked = EnumSet.noneOf(EntityType.class);
            for (int i = 2; i < args.length; i++) {
                Optional<EntityType> parsed = MobTypes.parse(args[i]);
                if (parsed.isEmpty()) {
                    player.sendMessage(PREFIX + "'" + args[i] + "' is not a known mob type. "
                            + "Zone was not created.");
                    return;
                }
                if (!blocked.add(parsed.get())) {
                    player.sendMessage(PREFIX + "Duplicate mob '" + parsed.get().name()
                            + "'. Zone was not created.");
                    return;
                }
            }
        } else {
            blocked = EnumSet.of(EntityType.SLIME);
        }

        Zone zone = null;
        String source = null;
        if (worldEditAvailable()) {
            WorldEditHook.SelectionResult result;
            try {
                result = WorldEditHook.selection(player, name, blocked);
            } catch (LinkageError | RuntimeException e) {
                getLogger().log(Level.SEVERE, "WorldEdit selection lookup failed", e);
                player.sendMessage(PREFIX + "Could not read your WorldEdit selection "
                        + "(WorldEdit API error; see server log). Zone was not created. "
                        + "Fix WorldEdit, or disable it to use pos1/pos2.");
                return;
            }
            switch (result.status()) {
                case COMPLETE -> {
                    zone = result.zone();
                    source = "WorldEdit selection";
                }
                case INCOMPLETE -> {
                    player.sendMessage(PREFIX + "Your WorldEdit selection is incomplete "
                            + "(only one corner set). Finish it, or clear it with //sel to use pos1/pos2. "
                            + "Zone was not created.");
                    return;
                }
                case NON_CUBOID -> {
                    player.sendMessage(PREFIX + "Only cuboid selections are supported. "
                            + "Switch with //sel cuboid and select again. Zone was not created.");
                    return;
                }
                case NO_SELECTION -> {
                    // Fall through to pos1/pos2.
                }
            }
        }
        if (zone == null) {
            Corner[] pair = corners.get(player.getUniqueId());
            if (pair != null && pair[0] != null && pair[1] != null) {
                if (!pair[0].worldUuid().equals(pair[1].worldUuid())) {
                    player.sendMessage(PREFIX + "pos1 and pos2 are in different worlds. "
                            + "Set both corners again in one world.");
                    return;
                }
                if (!pair[0].worldUuid().equals(player.getWorld().getUID())) {
                    player.sendMessage(PREFIX + "Your pos1/pos2 corners are in world '"
                            + pair[0].worldName() + "', not your current world. "
                            + "Set them again here to avoid using stale coordinates.");
                    return;
                }
                zone = Zone.of(name, pair[0].worldUuid(), pair[0].worldName(),
                        pair[0].x(), pair[0].y(), pair[0].z(),
                        pair[1].x(), pair[1].y(), pair[1].z(), blocked);
                source = "pos1/pos2 corners";
            }
        }
        if (zone == null) {
            player.sendMessage(worldEditAvailable()
                    ? PREFIX + "No WorldEdit selection and no pos1/pos2 corners. "
                            + "Select a cuboid with the WorldEdit wand, or set /msf pos1 and pos2 first."
                    : PREFIX + "Set /msf pos1 and /msf pos2 first "
                            + "(or install WorldEdit to use its selection).");
            return;
        }
        if (!zone.hasValidBounds()) {
            player.sendMessage(PREFIX + "Selection is out of range (X/Z within +/-"
                    + Zone.MAX_HORIZONTAL + ", Y within +/-" + Zone.MAX_VERTICAL
                    + ") or too large. Zone was not created.");
            return;
        }

        ZoneStore.State next = nextState();
        next.zones().put(name.toLowerCase(Locale.ROOT), zone);
        if (!commitState(player, next, redefine ? "redefine" : "create")) {
            return;
        }
        if (redefine) {
            cancelShowTasksFor(name.toLowerCase(Locale.ROOT));
        }
        player.sendMessage(PREFIX + (redefine ? "Redefined" : "Created") + " zone '" + zone.name()
                + "' from " + source + " in " + zone.worldName()
                + " (" + zone.sizeX() + "x" + zone.sizeY() + "x" + zone.sizeZ()
                + ", " + zone.volume() + " blocks) blocking natural spawns of: "
                + mobList(zone) + ".");
    }

    private void cmdList(CommandSender sender) {
        if (manager.zones().isEmpty()) {
            sender.sendMessage(PREFIX + "No zones yet. Select an area and use /msf create <name>.");
            return;
        }
        sender.sendMessage(PREFIX + manager.zones().size() + " zone(s):");
        manager.zones().values().stream()
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                .forEach(z -> sender.sendMessage(" - " + z.name() + " (" + worldLabel(z) + ", "
                        + z.sizeX() + "x" + z.sizeY() + "x" + z.sizeZ()
                        + ") blocks: " + mobList(z)));
    }

    private String worldLabel(Zone z) {
        if (z.worldUuid() == null) {
            return z.worldName() + " [unresolved: world not loaded]";
        }
        return z.worldName() + " [" + z.worldUuid().toString().substring(0, 8) + "]";
    }

    private void sendInfo(CommandSender sender, Zone z) {
        sender.sendMessage(PREFIX + "Zone '" + z.name() + "' in " + worldLabel(z));
        sender.sendMessage("  min: " + z.minX() + ", " + z.minY() + ", " + z.minZ());
        sender.sendMessage("  max: " + z.maxX() + ", " + z.maxY() + ", " + z.maxZ());
        sender.sendMessage("  size: " + z.sizeX() + "x" + z.sizeY() + "x" + z.sizeZ()
                + " (" + z.volume() + " blocks)");
        sender.sendMessage("  blocked mobs (natural spawns): " + mobList(z));
        if (!z.isBound()) {
            sender.sendMessage("  note: world not loaded yet; zone is inactive until it loads.");
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(PREFIX + "Block natural spawns of chosen mobs in selected areas.");
        sender.sendMessage(" /msf create <name> [MOB...] - create zone (default mob: SLIME)");
        sender.sendMessage(" /msf redefine <name>        - replace a zone's area (mob list kept)");
        sender.sendMessage(" /msf mob add|remove|list <zone> [MOB] - edit a zone's blocked mobs");
        sender.sendMessage(" /msf chunk on|off|auto      - slime-chunk override (selection or current chunk)");
        sender.sendMessage(" /msf chunk info|list        - slime-chunk override status");
        sender.sendMessage(" /msf list                   - list zones");
        sender.sendMessage(" /msf info <name>            - show zone bounds and blocked mobs");
        sender.sendMessage(" /msf remove <name>          - delete a zone");
        sender.sendMessage(" /msf show <name>            - particle outline of a zone");
        sender.sendMessage(" /msf pos1 | pos2            - set fallback selection corners");
        sender.sendMessage(" /msf check                  - slime chunk / override / zone status here");
        sender.sendMessage(" /msf reload                 - reload config and zones");
    }

    // ------------------------------------------------------------------ show particles

    /** Only particles that need no extra data can be spawned bare. */
    static boolean isUsableParticleDataType(Class<?> dataType) {
        return dataType == Void.class;
    }

    private Particle configuredParticle() {
        String name = getConfig().getString("show.particle", "END_ROD");
        Particle particle;
        try {
            particle = Particle.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            getLogger().warning("Unknown show.particle '" + name + "'; using END_ROD.");
            return Particle.END_ROD;
        }
        if (!isUsableParticleDataType(particle.getDataType())) {
            getLogger().warning("show.particle '" + name + "' requires extra data ("
                    + particle.getDataType().getSimpleName() + ") and cannot be used; using END_ROD.");
            return Particle.END_ROD;
        }
        return particle;
    }

    private void showZone(Player player, Zone zone) {
        if (!zone.isBound() || !player.getWorld().getUID().equals(zone.worldUuid())) {
            player.sendMessage(PREFIX + "Zone '" + zone.name() + "' is in world "
                    + worldLabel(zone) + ".");
            return;
        }
        int seconds = Math.max(1, Math.min(30, getConfig().getInt("show.duration-seconds", 5)));
        Particle particle = configuredParticle();
        List<Location> points = outlinePoints(player, zone);
        cancelShowTask(player.getUniqueId());
        player.sendMessage(PREFIX + "Showing zone '" + zone.name() + "' for " + seconds + "s.");
        UUID playerId = player.getUniqueId();
        BukkitTask task = new BukkitRunnable() {
            private int runs;

            @Override
            public void run() {
                if (!player.isOnline()
                        || !player.getWorld().getUID().equals(zone.worldUuid())
                        || runs++ >= seconds * 2) {
                    cancel();
                    showTasks.remove(playerId);
                    return;
                }
                for (Location point : points) {
                    player.spawnParticle(particle, point, 1, 0, 0, 0, 0);
                }
            }
        }.runTaskTimer(this, 0L, 10L);
        showTasks.put(playerId, new ShowTask(zone.name().toLowerCase(Locale.ROOT), task));
    }

    private void cancelShowTask(UUID playerId) {
        ShowTask show = showTasks.remove(playerId);
        if (show != null) {
            show.task().cancel();
        }
    }

    private void cancelShowTasksFor(String zoneKey) {
        showTasks.entrySet().removeIf(entry -> {
            if (entry.getValue().zoneKey().equals(zoneKey)) {
                entry.getValue().task().cancel();
                return true;
            }
            return false;
        });
    }

    private void cancelAllShowTasks() {
        for (ShowTask show : showTasks.values()) {
            show.task().cancel();
        }
        showTasks.clear();
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        cancelShowTask(id);
        corners.remove(id);
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        cancelShowTask(event.getPlayer().getUniqueId());
    }

    /** Edge points of the cuboid, step-scaled and capped so huge zones stay cheap. */
    private List<Location> outlinePoints(Player player, Zone z) {
        double x0 = z.minX(), x1 = z.maxX() + 1.0;
        double y0 = z.minY(), y1 = z.maxY() + 1.0;
        double z0 = z.minZ(), z1 = z.maxZ() + 1.0;
        double longest = Math.max(Math.max(x1 - x0, y1 - y0), z1 - z0);
        double step = Math.max(1.0, longest / 64.0); // at most ~64 points per edge
        List<Location> points = new ArrayList<>();
        double[][] cornersXZ = {{x0, z0}, {x0, z1}, {x1, z0}, {x1, z1}};
        for (double[] c : cornersXZ) { // vertical edges
            for (double y = y0; y <= y1; y += step) {
                points.add(new Location(player.getWorld(), c[0], y, c[1]));
            }
        }
        for (double y : new double[]{y0, y1}) { // horizontal edges, top and bottom
            for (double x = x0; x <= x1; x += step) {
                points.add(new Location(player.getWorld(), x, y, z0));
                points.add(new Location(player.getWorld(), x, y, z1));
            }
            for (double zz = z0; zz <= z1; zz += step) {
                points.add(new Location(player.getWorld(), x0, y, zz));
                points.add(new Location(player.getWorld(), x1, y, zz));
            }
        }
        return points;
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            return List.of();
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            return filter(SUBCOMMANDS, prefix);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (List.of("info", "remove", "redefine", "show").contains(sub)) {
                return filter(zoneNames(), prefix);
            }
            if (sub.equals("mob")) {
                return filter(MOB_SUBCOMMANDS, prefix);
            }
            if (sub.equals("chunk")) {
                return filter(CHUNK_SUBCOMMANDS, prefix);
            }
            return List.of();
        }
        if (args.length == 3 && sub.equals("mob")) {
            return filter(zoneNames(), prefix);
        }
        if (args.length == 4 && sub.equals("mob")
                && List.of("add", "remove").contains(args[1].toLowerCase(Locale.ROOT))) {
            return filter(MobTypes.allNames(), prefix);
        }
        if (args.length >= 3 && sub.equals("create")) {
            return filter(MobTypes.allNames(), prefix);
        }
        return List.of();
    }

    private List<String> zoneNames() {
        return manager.zones().values().stream().map(Zone::name)
                .sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    private static List<String> filter(List<String> candidates, String prefixLower) {
        return candidates.stream()
                .filter(c -> c.toLowerCase(Locale.ROOT).startsWith(prefixLower))
                .toList();
    }
}
