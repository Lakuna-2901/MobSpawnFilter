package dev.lakuna.mobspawnfilter;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;

/**
 * Which entity types may be listed as blocked mobs, and name parsing.
 *
 * A blockable type must be a living mob: {@code isAlive()}, backed by a
 * {@link LivingEntity} class, and not a player. Armor stands are living
 * entities in the API but are furniture, not mobs, so they are excluded
 * explicitly. Items such as boats and item frames fail the living check.
 *
 * Unknown names are never silently ignored: parsing returns empty and the
 * caller must reject the input.
 */
final class MobTypes {

    private MobTypes() {
    }

    static boolean isBlockable(EntityType type) {
        if (type == null || type == EntityType.PLAYER || type == EntityType.ARMOR_STAND) {
            return false;
        }
        Class<?> entityClass = type.getEntityClass();
        return type.isAlive()
                && entityClass != null
                && LivingEntity.class.isAssignableFrom(entityClass);
    }

    /** Case-insensitive parse; empty if unknown or not a blockable mob. */
    static Optional<EntityType> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        EntityType type;
        try {
            type = EntityType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return isBlockable(type) ? Optional.of(type) : Optional.empty();
    }

    /** All blockable mob names, sorted, for tab completion. */
    static List<String> allNames() {
        return Arrays.stream(EntityType.values())
                .filter(MobTypes::isBlockable)
                .map(Enum::name)
                .sorted()
                .toList();
    }
}
