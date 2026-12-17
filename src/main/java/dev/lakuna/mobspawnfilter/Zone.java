package dev.lakuna.mobspawnfilter;

import java.util.Collection;
import java.util.EnumSet;
import java.util.UUID;
import java.util.regex.Pattern;

import org.bukkit.entity.EntityType;

/**
 * A named cuboid area in which natural spawns of the listed mob types are
 * suppressed. Bounds are inclusive block coordinates, normalized so
 * min &lt;= max.
 *
 * The world is identified primarily by UUID ({@code worldUuid}); the world
 * name is kept for display/management only. A legacy zone loaded from an
 * old zones.yml that only stored the world name has a null UUID until it
 * can be bound to a loaded world; unbound zones are inactive and are never
 * auto-deleted.
 *
 * The blocked-mob set is defensively copied on construction and on access,
 * so a Zone is effectively immutable.
 */
public record Zone(String name, UUID worldUuid, String worldName,
                   int minX, int minY, int minZ,
                   int maxX, int maxY, int maxZ,
                   EnumSet<EntityType> blockedMobs) {

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    /** Vanilla world border is at +/-30,000,000; coordinates beyond are invalid. */
    public static final int MAX_HORIZONTAL = 30_000_000;
    /** Generous Y bound (vanilla build height is far inside this). */
    public static final int MAX_VERTICAL = 2048;

    public Zone {
        // Defensive copy; EnumSet.copyOf handles an empty EnumSet source.
        blockedMobs = blockedMobs == null
                ? EnumSet.noneOf(EntityType.class)
                : EnumSet.copyOf(blockedMobs);
    }

    /** Returns a copy so callers cannot mutate this zone's set. */
    @Override
    public EnumSet<EntityType> blockedMobs() {
        return EnumSet.copyOf(blockedMobs);
    }

    /** True if natural spawns of {@code type} are blocked in this zone. */
    public boolean blocks(EntityType type) {
        return blockedMobs.contains(type);
    }

    public static boolean isValidName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    public static boolean isValidCoordinate(int x, int y, int z) {
        return x >= -MAX_HORIZONTAL && x <= MAX_HORIZONTAL
                && z >= -MAX_HORIZONTAL && z <= MAX_HORIZONTAL
                && y >= -MAX_VERTICAL && y <= MAX_VERTICAL;
    }

    /** Creates a zone from two arbitrary corners, normalizing each axis. */
    public static Zone of(String name, UUID worldUuid, String worldName,
                          int x1, int y1, int z1,
                          int x2, int y2, int z2,
                          Collection<EntityType> blockedMobs) {
        EnumSet<EntityType> blocked = blockedMobs == null || blockedMobs.isEmpty()
                ? EnumSet.noneOf(EntityType.class)
                : EnumSet.copyOf(blockedMobs);
        return new Zone(name, worldUuid, worldName,
                Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2),
                blocked);
    }

    /** Legacy/default zone blocking only slimes (SlimeFreeZone behaviour). */
    public static Zone ofSlimeOnly(String name, UUID worldUuid, String worldName,
                                   int x1, int y1, int z1,
                                   int x2, int y2, int z2) {
        return of(name, worldUuid, worldName, x1, y1, z1, x2, y2, z2,
                EnumSet.of(EntityType.SLIME));
    }

    /** True once this zone is bound to a world UUID and therefore active. */
    public boolean isBound() {
        return worldUuid != null;
    }

    public Zone withWorld(UUID uuid, String displayName) {
        return new Zone(name, uuid, displayName, minX, minY, minZ, maxX, maxY, maxZ, blockedMobs);
    }

    public Zone withBlockedMobs(Collection<EntityType> blocked) {
        EnumSet<EntityType> set = blocked == null || blocked.isEmpty()
                ? EnumSet.noneOf(EntityType.class)
                : EnumSet.copyOf(blocked);
        return new Zone(name, worldUuid, worldName, minX, minY, minZ, maxX, maxY, maxZ, set);
    }

    public boolean contains(UUID world, double x, double y, double z) {
        if (worldUuid == null || !worldUuid.equals(world)) {
            return false;
        }
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        return bx >= minX && bx <= maxX
                && by >= minY && by <= maxY
                && bz >= minZ && bz <= maxZ;
    }

    /**
     * Inclusive block count. Casts to long before subtracting so extreme
     * coordinates cannot overflow int first, and uses multiplyExact so an
     * unrepresentable volume is reported (ArithmeticException) instead of
     * silently wrapping.
     */
    public long volume() {
        long sizeX = (long) maxX - minX + 1;
        long sizeY = (long) maxY - minY + 1;
        long sizeZ = (long) maxZ - minZ + 1;
        return Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ);
    }

    /** True if bounds are in range and the volume is representable. */
    public boolean hasValidBounds() {
        if (!isValidCoordinate(minX, minY, minZ) || !isValidCoordinate(maxX, maxY, maxZ)) {
            return false;
        }
        try {
            volume();
            return true;
        } catch (ArithmeticException e) {
            return false;
        }
    }

    public int sizeX() { return maxX - minX + 1; }
    public int sizeY() { return maxY - minY + 1; }
    public int sizeZ() { return maxZ - minZ + 1; }
}
