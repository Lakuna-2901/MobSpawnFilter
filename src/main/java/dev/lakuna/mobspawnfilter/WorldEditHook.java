package dev.lakuna.mobspawnfilter;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import java.util.Collection;

import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/**
 * All WorldEdit API access lives here. This class is only loaded when the
 * WorldEdit plugin is present and enabled (checked by the main plugin class
 * first), so the plugin works without WorldEdit installed.
 */
final class WorldEditHook {

    private WorldEditHook() {
    }

    enum SelectionStatus {
        /** Complete cuboid selection; {@code zone} is set. */
        COMPLETE,
        /** No selection points at all in the player's current world. */
        NO_SELECTION,
        /** Cuboid selection started but not finished (only one corner). */
        INCOMPLETE,
        /** A selection exists but is not a cuboid. */
        NON_CUBOID
    }

    record SelectionResult(SelectionStatus status, Zone zone) {
        static SelectionResult of(SelectionStatus status) {
            return new SelectionResult(status, null);
        }
    }

    /** Raw cuboid bounds of a complete selection (for chunk bulk ops). */
    record BoundsResult(SelectionStatus status, int minX, int minY, int minZ,
                        int maxX, int maxY, int maxZ) {
        static BoundsResult of(SelectionStatus status) {
            return new BoundsResult(status, 0, 0, 0, 0, 0, 0);
        }
    }

    static BoundsResult selectionBounds(Player player) {
        World bukkitWorld = player.getWorld();
        LocalSession session = WorldEdit.getInstance().getSessionManager()
                .get(BukkitAdapter.adapt(player));
        RegionSelector selector = session.getRegionSelector(BukkitAdapter.adapt(bukkitWorld));
        try {
            selector.getPrimaryPosition();
        } catch (IncompleteRegionException e) {
            return BoundsResult.of(SelectionStatus.NO_SELECTION);
        }
        if (!(selector instanceof CuboidRegionSelector)) {
            return BoundsResult.of(SelectionStatus.NON_CUBOID);
        }
        if (!selector.isDefined()) {
            return BoundsResult.of(SelectionStatus.INCOMPLETE);
        }
        Region region;
        try {
            region = selector.getRegion();
        } catch (IncompleteRegionException e) {
            return BoundsResult.of(SelectionStatus.INCOMPLETE);
        }
        if (!(region instanceof CuboidRegion)) {
            return BoundsResult.of(SelectionStatus.NON_CUBOID);
        }
        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        return new BoundsResult(SelectionStatus.COMPLETE,
                min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
    }

    /**
     * Reads the player's WorldEdit selection in their current world and
     * classifies it. Linkage/API errors propagate to the caller, which
     * reports them without falling back to pos1/pos2.
     */
    static SelectionResult selection(Player player, String name, Collection<EntityType> blockedMobs) {
        World bukkitWorld = player.getWorld();
        LocalSession session = WorldEdit.getInstance().getSessionManager()
                .get(BukkitAdapter.adapt(player));
        RegionSelector selector = session.getRegionSelector(BukkitAdapter.adapt(bukkitWorld));

        try {
            selector.getPrimaryPosition();
        } catch (IncompleteRegionException e) {
            return SelectionResult.of(SelectionStatus.NO_SELECTION);
        }
        if (!(selector instanceof CuboidRegionSelector)) {
            return SelectionResult.of(SelectionStatus.NON_CUBOID);
        }
        if (!selector.isDefined()) {
            return SelectionResult.of(SelectionStatus.INCOMPLETE);
        }
        Region region;
        try {
            region = selector.getRegion();
        } catch (IncompleteRegionException e) {
            return SelectionResult.of(SelectionStatus.INCOMPLETE);
        }
        if (!(region instanceof CuboidRegion)) {
            return SelectionResult.of(SelectionStatus.NON_CUBOID);
        }
        BlockVector3 min = region.getMinimumPoint();
        BlockVector3 max = region.getMaximumPoint();
        Zone zone = Zone.of(name, bukkitWorld.getUID(), bukkitWorld.getName(),
                min.x(), min.y(), min.z(),
                max.x(), max.y(), max.z(), blockedMobs);
        return new SelectionResult(SelectionStatus.COMPLETE, zone);
    }
}
