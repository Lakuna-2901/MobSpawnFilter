package dev.lakuna.mobspawnfilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.UUID;

import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

class ZoneTest {

    private static final UUID WORLD = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void normalizesReversedCorners() {
        Zone z = Zone.ofSlimeOnly("base", WORLD, "world", 10, 40, 10, -5, -60, -5);
        assertEquals(-5, z.minX());
        assertEquals(10, z.maxX());
        assertEquals(-60, z.minY());
        assertEquals(40, z.maxY());
        assertEquals(16, z.sizeX());
        assertEquals(101, z.sizeY());
    }

    @Test
    void containsIsInclusiveAndWorldUuidScoped() {
        Zone z = Zone.ofSlimeOnly("base", WORLD, "world", 0, 0, 0, 15, 39, 15);
        assertTrue(z.contains(WORLD, 0.0, 0.0, 0.0));
        assertTrue(z.contains(WORLD, 15.9, 39.9, 15.9));
        assertFalse(z.contains(WORLD, 16.0, 10, 10));
        assertFalse(z.contains(WORLD, 8, 40.0, 8));
        assertFalse(z.contains(OTHER, 8, 10, 8));
        assertFalse(z.contains(WORLD, -0.1, 10, 8));
    }

    @Test
    void unboundLegacyZoneContainsNothing() {
        Zone z = Zone.ofSlimeOnly("base", null, "world", 0, 0, 0, 15, 39, 15);
        assertFalse(z.isBound());
        assertFalse(z.contains(WORLD, 8, 10, 8));
    }

    @Test
    void blockedMobsArePerZoneAndImmutable() {
        Zone a = Zone.of("a", WORLD, "world", 0, 0, 0, 15, 39, 15,
                EnumSet.of(EntityType.SLIME, EntityType.CREEPER));
        Zone b = Zone.of("b", WORLD, "world", 0, 0, 0, 15, 39, 15,
                EnumSet.of(EntityType.ZOMBIE));
        assertTrue(a.blocks(EntityType.SLIME));
        assertTrue(a.blocks(EntityType.CREEPER));
        assertFalse(a.blocks(EntityType.ZOMBIE));
        assertTrue(b.blocks(EntityType.ZOMBIE));
        assertFalse(b.blocks(EntityType.SLIME));
        // Mutating the returned set must not affect the zone.
        a.blockedMobs().clear();
        assertTrue(a.blocks(EntityType.SLIME));
        // Empty set blocks nothing.
        Zone empty = a.withBlockedMobs(EnumSet.noneOf(EntityType.class));
        assertFalse(empty.blocks(EntityType.SLIME));
        assertTrue(empty.blockedMobs().isEmpty());
    }

    @Test
    void volumeUsesInclusiveBounds() {
        Zone z = Zone.ofSlimeOnly("chunk", WORLD, "world", 0, 0, 0, 15, 0, 15);
        assertEquals(256L, z.volume());
    }

    @Test
    void volumeCastsBeforeSubtractingAndDetectsOverflow() {
        Zone extreme = new Zone("x", WORLD, "world",
                Integer.MIN_VALUE, 0, 0, Integer.MAX_VALUE, 0, 0,
                EnumSet.of(EntityType.SLIME));
        assertEquals(4294967296L, extreme.volume());
        Zone huge = Zone.ofSlimeOnly("huge", WORLD, "world",
                -Zone.MAX_HORIZONTAL, -Zone.MAX_VERTICAL, -Zone.MAX_HORIZONTAL,
                Zone.MAX_HORIZONTAL, Zone.MAX_VERTICAL, Zone.MAX_HORIZONTAL);
        assertThrows(ArithmeticException.class, huge::volume);
        assertFalse(huge.hasValidBounds());
    }

    @Test
    void coordinateRangeValidation() {
        assertTrue(Zone.isValidCoordinate(Zone.MAX_HORIZONTAL, Zone.MAX_VERTICAL, -Zone.MAX_HORIZONTAL));
        assertFalse(Zone.isValidCoordinate(Zone.MAX_HORIZONTAL + 1, 0, 0));
        assertFalse(Zone.isValidCoordinate(0, Zone.MAX_VERTICAL + 1, 0));
        assertFalse(Zone.isValidCoordinate(0, 0, -Zone.MAX_HORIZONTAL - 1));
        Zone ok = Zone.ofSlimeOnly("ok", WORLD, "world", 0, -64, 0, 1000, 320, 1000);
        assertTrue(ok.hasValidBounds());
    }

    @Test
    void nameValidation() {
        assertTrue(Zone.isValidName("base"));
        assertTrue(Zone.isValidName("Underground-Base_2"));
        assertTrue(Zone.isValidName("a".repeat(32)));
        assertFalse(Zone.isValidName(""));
        assertFalse(Zone.isValidName("a".repeat(33)));
        assertFalse(Zone.isValidName("has space"));
        assertFalse(Zone.isValidName("dot.name"));
        assertFalse(Zone.isValidName(null));
    }

    @Test
    void particleDataTypePredicate() {
        assertTrue(MobSpawnFilterPlugin.isUsableParticleDataType(Void.class));
        assertFalse(MobSpawnFilterPlugin.isUsableParticleDataType(String.class));
        assertFalse(MobSpawnFilterPlugin.isUsableParticleDataType(Object.class));
    }

    @Test
    void mobTypeValidation() {
        assertEquals(EntityType.SLIME, MobTypes.parse("slime").orElseThrow());
        assertEquals(EntityType.CREEPER, MobTypes.parse(" Creeper ").orElseThrow());
        assertEquals(EntityType.ZOMBIE_VILLAGER, MobTypes.parse("ZOMBIE_VILLAGER").orElseThrow());
        assertTrue(MobTypes.parse("NOT_A_MOB").isEmpty());
        assertTrue(MobTypes.parse("ARMOR_STAND").isEmpty());
        assertTrue(MobTypes.parse("ITEM_FRAME").isEmpty());
        assertTrue(MobTypes.parse("BOAT").isEmpty());
        assertTrue(MobTypes.parse("PLAYER").isEmpty());
        assertTrue(MobTypes.parse("").isEmpty());
        assertTrue(MobTypes.parse(null).isEmpty());
        assertTrue(MobTypes.allNames().contains("SLIME"));
        assertFalse(MobTypes.allNames().contains("ARMOR_STAND"));
    }
}
