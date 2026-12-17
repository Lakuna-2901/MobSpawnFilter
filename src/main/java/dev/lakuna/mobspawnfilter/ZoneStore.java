package dev.lakuna.mobspawnfilter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

/**
 * Persistence for zones.yml, separated from the plugin class so the
 * failure behaviour can be unit tested without a server.
 *
 * Schema: current files carry {@code schema-version: 3}, a
 * {@code blocked-mobs} list per zone (possibly empty), and a
 * {@code slime-chunk-overrides} list. Schema-2 files (blocked-mobs, no
 * overrides) and legacy SlimeFreeZone files (no schema version, no
 * blocked-mobs; migrate to blocked={SLIME}) load cleanly. In a schema-2+
 * file a missing blocked-mobs field is corruption, not legacy. Unknown
 * schema versions are rejected.
 * Unknown / non-mob / duplicate mob names are rejected, never ignored.
 *
 * A schema-3 file must contain both {@code zones} and
 * {@code slime-chunk-overrides} (the valid empty form is
 * {@code zones: {}} plus {@code slime-chunk-overrides: []}); a missing
 * section is corruption (R08), never silently empty data. Chunk
 * coordinates are validated against the same range used at registration.
 *
 * Load contract: a missing file and a valid empty file both mean "0 zones".
 * Anything else that cannot be parsed and fully validated throws
 * {@link ZoneStoreException}; callers must keep their previous in-memory
 * state and must not overwrite the file in that case.
 *
 * Save contract: the new content is written to a temp file in the same
 * directory and then moved over zones.yml with ATOMIC_MOVE only. If the
 * filesystem cannot move atomically, the save is refused (no plain-replace
 * fallback, whose failure state Java does not guarantee). On any failure
 * the temp file is removed, the original file is left untouched, and
 * IOException propagates so callers can roll back.
 */
final class ZoneStore {

    static final int SCHEMA_VERSION = 3;

    private ZoneStore() {
    }

    static final class ZoneStoreException extends Exception {
        ZoneStoreException(String message) {
            super(message);
        }

        ZoneStoreException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** A loaded world as seen by the migration logic. */
    record WorldRef(String name, UUID uuid) {
    }

    record ReconcileResult(Map<String, Zone> zones, boolean changed) {
    }

    /**
     * Load outcome. {@code legacyFormat} is true when the file had no
     * schema-version (SlimeFreeZone format) and contained zones, meaning
     * the in-memory state is a migration that a later successful save will
     * persist as schema 2.
     */
    /** Full persisted state: zones plus slime-chunk overrides. */
    record State(Map<String, Zone> zones,
                 Map<SlimeChunkOverride.Key, SlimeChunkOverride> overrides) {
        static State empty() {
            return new State(new LinkedHashMap<>(), new LinkedHashMap<>());
        }
    }

    record LoadResult(State state, boolean legacyFormat) {
    }

    /** Moves the temp file into place; injectable for failure tests. */
    @FunctionalInterface
    interface FileMover {
        void move(Path temp, Path target) throws IOException;
    }

    /** Atomic move only; AtomicMoveNotSupportedException propagates. */
    static final FileMover ATOMIC_MOVER = (temp, target) -> Files.move(temp, target,
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

    // ------------------------------------------------------------------ load

    /**
     * Loads and fully validates zones.yml into a fresh map keyed by
     * lower-case zone name. Never touches caller state.
     */
    static LoadResult load(File file) throws ZoneStoreException {
        Map<String, Zone> result = new LinkedHashMap<>();
        if (!file.exists()) {
            return new LoadResult(State.empty(), false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            // Deliberately NOT YamlConfiguration.loadConfiguration(), which
            // swallows parse errors and returns an empty config.
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ZoneStoreException("could not parse " + file.getName() + ": " + e.getMessage(), e);
        }

        Integer schema = parseSchemaVersion(yaml, file);
        boolean legacy = schema == null;

        if (!yaml.contains("zones")) {
            if (schema == null && yaml.getKeys(false).isEmpty()) {
                return new LoadResult(State.empty(), false); // valid empty legacy file
            }
            // R08: a schema-versioned file must carry its sections. In
            // particular "schema-version: 3" alone (or with only
            // slime-chunk-overrides) is corrupt, not empty data: treating
            // it as empty would skip the reload write-protection and a
            // later save would silently drop the real zones. The valid
            // schema-3 empty form is zones: {} + slime-chunk-overrides: [].
            throw new ZoneStoreException(file.getName() + " has no 'zones' section"
                    + (schema != null
                            ? " (schema " + schema + " requires 'zones'"
                                    + (schema >= 3 ? " and 'slime-chunk-overrides'" : "") + ")"
                            : ""));
        }
        ConfigurationSection section = yaml.getConfigurationSection("zones");
        if (section == null) {
            throw new ZoneStoreException("'zones' in " + file.getName() + " is not a mapping");
        }
        for (String key : section.getKeys(false)) {
            Zone zone = parseZone(section, key, file, legacy);
            String lower = key.toLowerCase(Locale.ROOT);
            if (result.putIfAbsent(lower, zone) != null) {
                throw new ZoneStoreException("duplicate zone name (case-insensitive): " + key);
            }
        }
        Map<SlimeChunkOverride.Key, SlimeChunkOverride> overrides = parseOverrides(yaml, file, schema);
        boolean migrated = legacy && !result.isEmpty() || (schema != null && schema < SCHEMA_VERSION);
        return new LoadResult(new State(result, overrides), migrated);
    }

    private static Map<SlimeChunkOverride.Key, SlimeChunkOverride> parseOverrides(
            YamlConfiguration yaml, File file, Integer schema) throws ZoneStoreException {
        Map<SlimeChunkOverride.Key, SlimeChunkOverride> result = new LinkedHashMap<>();
        if (!yaml.contains("slime-chunk-overrides")) {
            if (schema != null && schema >= 3) {
                throw new ZoneStoreException(file.getName()
                        + " is schema " + schema + " but has no 'slime-chunk-overrides' section");
            }
            return result; // legacy / schema-2: no overrides yet
        }
        Object raw = yaml.get("slime-chunk-overrides");
        if (!(raw instanceof List<?> list)) {
            throw new ZoneStoreException("'slime-chunk-overrides' in " + file.getName()
                    + " must be a list");
        }
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw new ZoneStoreException("'slime-chunk-overrides' entries must be mappings");
            }
            Object worldRaw = map.get("world");
            if (!(worldRaw instanceof String worldName) || worldName.isBlank()) {
                throw new ZoneStoreException("slime-chunk override: missing or invalid 'world'");
            }
            Object uuidRaw = map.get("world-uuid");
            if (!(uuidRaw instanceof String uuidText)) {
                throw new ZoneStoreException("slime-chunk override in '" + worldName
                        + "': 'world-uuid' (string) is required");
            }
            UUID worldUuid;
            try {
                worldUuid = UUID.fromString(uuidText.trim());
            } catch (IllegalArgumentException e) {
                throw new ZoneStoreException("slime-chunk override: invalid 'world-uuid': "
                        + uuidText, e);
            }
            int chunkX = requireMapInt(map, "chunk-x");
            int chunkZ = requireMapInt(map, "chunk-z");
            if (!SlimeChunkOverride.isValidChunkCoord(chunkX, chunkZ)) {
                throw new ZoneStoreException("slime-chunk override: chunk coordinates out of range: "
                        + chunkX + ", " + chunkZ);
            }
            Object modeRaw = map.get("mode");
            SlimeChunkOverride.Mode mode;
            if (modeRaw instanceof Boolean bool) {
                // YAML 1.1 parsers read unquoted ON/OFF as booleans.
                mode = bool ? SlimeChunkOverride.Mode.ON : SlimeChunkOverride.Mode.OFF;
            } else if (modeRaw instanceof String modeText) {
                mode = switch (modeText.trim().toUpperCase(Locale.ROOT)) {
                    case "ON", "FORCE_ON" -> SlimeChunkOverride.Mode.ON;
                    case "OFF", "FORCE_OFF" -> SlimeChunkOverride.Mode.OFF;
                    default -> throw new ZoneStoreException(
                            "slime-chunk override: invalid mode '" + modeText + "' (ON or OFF)");
                };
            } else {
                throw new ZoneStoreException("slime-chunk override: 'mode' must be ON or OFF");
            }
            SlimeChunkOverride override =
                    new SlimeChunkOverride(worldUuid, worldName, chunkX, chunkZ, mode);
            if (result.putIfAbsent(override.key(), override) != null) {
                throw new ZoneStoreException("duplicate slime-chunk override for chunk "
                        + chunkX + ", " + chunkZ + " in world '" + worldName + "'");
            }
        }
        return result;
    }

    private static int requireMapInt(Map<?, ?> map, String field) throws ZoneStoreException {
        Object raw = map.get(field);
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        throw new ZoneStoreException("slime-chunk override: '" + field
                + "' is missing or not an integer");
    }

    /** Null = absent (legacy). Present must be the integer 2. */
    private static Integer parseSchemaVersion(YamlConfiguration yaml, File file)
            throws ZoneStoreException {
        Object raw = yaml.get("schema-version");
        if (raw == null) {
            return null;
        }
        long value;
        if (raw instanceof Integer i) {
            value = i;
        } else if (raw instanceof Long l) {
            value = l;
        } else {
            throw new ZoneStoreException("'schema-version' in " + file.getName()
                    + " must be an integer (was: " + raw.getClass().getSimpleName() + " " + raw + ")");
        }
        if (value < 2 || value > SCHEMA_VERSION) {
            throw new ZoneStoreException("unsupported schema-version " + value + " in "
                    + file.getName() + " (this version understands legacy files and schema 2.."
                    + SCHEMA_VERSION + ")");
        }
        return (int) value;
    }

    private static Zone parseZone(ConfigurationSection section, String key, File file, boolean legacy)
            throws ZoneStoreException {
        if (!Zone.isValidName(key)) {
            throw new ZoneStoreException("invalid zone name in " + file.getName() + ": '" + key + "'");
        }
        ConfigurationSection z = section.getConfigurationSection(key);
        if (z == null) {
            throw new ZoneStoreException("zone '" + key + "' is not a mapping");
        }
        Object worldRaw = z.get("world");
        if (!(worldRaw instanceof String worldName) || worldName.isBlank()) {
            throw new ZoneStoreException("zone '" + key + "': missing or invalid 'world' (string required)");
        }
        UUID worldUuid = null;
        Object uuidRaw = z.get("world-uuid");
        if (uuidRaw != null) {
            if (!(uuidRaw instanceof String uuidText)) {
                throw new ZoneStoreException("zone '" + key + "': 'world-uuid' must be a string");
            }
            try {
                worldUuid = UUID.fromString(uuidText.trim());
            } catch (IllegalArgumentException e) {
                throw new ZoneStoreException("zone '" + key + "': invalid 'world-uuid': " + uuidText, e);
            }
        }
        int minX = requireInt(z, key, "min-x");
        int minY = requireInt(z, key, "min-y");
        int minZ = requireInt(z, key, "min-z");
        int maxX = requireInt(z, key, "max-x");
        int maxY = requireInt(z, key, "max-y");
        int maxZ = requireInt(z, key, "max-z");
        EnumSet<EntityType> blocked = parseBlockedMobs(z, key, legacy);
        Zone zone = Zone.of(key, worldUuid, worldName, minX, minY, minZ, maxX, maxY, maxZ, blocked);
        if (!zone.hasValidBounds()) {
            throw new ZoneStoreException("zone '" + key + "': coordinates out of range "
                    + "(X/Z within +/-" + Zone.MAX_HORIZONTAL + ", Y within +/-" + Zone.MAX_VERTICAL
                    + ") or volume overflow");
        }
        return zone;
    }

    private static EnumSet<EntityType> parseBlockedMobs(ConfigurationSection z, String zoneName,
                                                        boolean legacy) throws ZoneStoreException {
        if (!z.contains("blocked-mobs")) {
            if (legacy) {
                // SlimeFreeZone format: slime-only by definition.
                return EnumSet.of(EntityType.SLIME);
            }
            throw new ZoneStoreException("zone '" + zoneName
                    + "': missing 'blocked-mobs' in a schema-versioned file");
        }
        Object raw = z.get("blocked-mobs");
        if (!(raw instanceof List<?> list)) {
            throw new ZoneStoreException("zone '" + zoneName + "': 'blocked-mobs' must be a list"
                    + " (was: " + (raw == null ? "null" : raw.getClass().getSimpleName()) + ")");
        }
        EnumSet<EntityType> blocked = EnumSet.noneOf(EntityType.class);
        for (Object entry : list) {
            if (!(entry instanceof String name)) {
                throw new ZoneStoreException("zone '" + zoneName
                        + "': 'blocked-mobs' entries must be strings (was: "
                        + (entry == null ? "null" : entry.getClass().getSimpleName() + " " + entry) + ")");
            }
            Optional<EntityType> type = MobTypes.parse(name);
            if (type.isEmpty()) {
                throw new ZoneStoreException("zone '" + zoneName + "': unknown or non-mob entity '"
                        + name + "' in 'blocked-mobs'");
            }
            if (!blocked.add(type.get())) {
                throw new ZoneStoreException("zone '" + zoneName
                        + "': duplicate mob '" + type.get().name() + "' in 'blocked-mobs'");
            }
        }
        return blocked;
    }

    private static int requireInt(ConfigurationSection z, String zoneName, String field)
            throws ZoneStoreException {
        Object raw = z.get(field);
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        throw new ZoneStoreException("zone '" + zoneName + "': '" + field
                + "' is missing or not an integer (was: "
                + (raw == null ? "absent" : raw.getClass().getSimpleName() + " " + raw) + ")");
    }

    // ------------------------------------------------------------------ save

    static void save(File file, State state) throws IOException {
        save(file, state, ATOMIC_MOVER);
    }

    /**
     * Writes state as schema 3 via a same-directory temp file and the given
     * mover (atomic in production). Throws IOException on failure, leaving
     * any pre-existing file untouched.
     */
    static void save(File file, State state, FileMover mover) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", SCHEMA_VERSION);
        List<Zone> sorted = new ArrayList<>(state.zones().values());
        sorted.sort(Comparator.comparing(Zone::name, String.CASE_INSENSITIVE_ORDER));
        if (sorted.isEmpty()) {
            yaml.set("zones", new LinkedHashMap<>());
        }
        for (Zone zone : sorted) {
            String path = "zones." + zone.name() + ".";
            yaml.set(path + "world", zone.worldName());
            if (zone.worldUuid() != null) {
                yaml.set(path + "world-uuid", zone.worldUuid().toString());
            }
            yaml.set(path + "min-x", zone.minX());
            yaml.set(path + "min-y", zone.minY());
            yaml.set(path + "min-z", zone.minZ());
            yaml.set(path + "max-x", zone.maxX());
            yaml.set(path + "max-y", zone.maxY());
            yaml.set(path + "max-z", zone.maxZ());
            List<String> mobs = zone.blockedMobs().stream().map(Enum::name).sorted().toList();
            yaml.set(path + "blocked-mobs", mobs);
        }
        List<Map<String, Object>> overrideList = new ArrayList<>();
        state.overrides().values().stream()
                .sorted(Comparator.comparing(SlimeChunkOverride::worldName)
                        .thenComparingInt(SlimeChunkOverride::chunkX)
                        .thenComparingInt(SlimeChunkOverride::chunkZ))
                .forEach(o -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("world", o.worldName());
                    entry.put("world-uuid", o.worldUuid().toString());
                    entry.put("chunk-x", o.chunkX());
                    entry.put("chunk-z", o.chunkZ());
                    // FORCE_ON/FORCE_OFF: plain ON/OFF would be read back as YAML 1.1 booleans.
                    entry.put("mode", o.mode() == SlimeChunkOverride.Mode.ON
                            ? "FORCE_ON" : "FORCE_OFF");
                    overrideList.add(entry);
                });
        yaml.set("slime-chunk-overrides", overrideList);
        String content = yaml.saveToString();

        Path target = file.toPath().toAbsolutePath();
        Path dir = target.getParent();
        Files.createDirectories(dir);
        Path temp = dir.resolve(target.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            mover.move(temp, target);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // Original failure is what matters.
            }
            throw e;
        }
    }

    // ------------------------------------------------------------------ migration

    /**
     * Binds legacy name-only zones to loaded worlds and refreshes display
     * names for UUID-bound zones whose world was renamed. Zones whose world
     * is not loaded stay unbound/inactive and are never deleted. A bound
     * zone is never re-bound to a different UUID just because a same-name
     * world exists. Pure: callers decide when/if to persist the candidate
     * and must not apply it to live state before a successful save (R03).
     */
    static ReconcileResult reconcile(Map<String, Zone> zones, Collection<WorldRef> loadedWorlds) {
        Map<String, Zone> result = new LinkedHashMap<>(zones);
        boolean changed = false;
        for (Map.Entry<String, Zone> entry : result.entrySet()) {
            Zone zone = entry.getValue();
            if (zone.worldUuid() == null) {
                WorldRef match = null;
                for (WorldRef world : loadedWorlds) {
                    if (world.name().equals(zone.worldName())) {
                        match = world;
                        break;
                    }
                    if (match == null && world.name().equalsIgnoreCase(zone.worldName())) {
                        match = world;
                    }
                }
                if (match != null) {
                    entry.setValue(zone.withWorld(match.uuid(), match.name()));
                    changed = true;
                }
            } else {
                for (WorldRef world : loadedWorlds) {
                    if (world.uuid().equals(zone.worldUuid())
                            && !world.name().equals(zone.worldName())) {
                        entry.setValue(zone.withWorld(zone.worldUuid(), world.name()));
                        changed = true;
                        break;
                    }
                }
            }
        }
        return new ReconcileResult(result, changed);
    }
}
