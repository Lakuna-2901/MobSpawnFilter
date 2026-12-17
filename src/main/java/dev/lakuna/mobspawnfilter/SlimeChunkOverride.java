package dev.lakuna.mobspawnfilter;

import java.util.UUID;

/**
 * Per-chunk slime-chunk override (slime only, user-added spec).
 *
 * ON: treat the chunk as a slime chunk. A Paper plugin cannot rewrite
 * vanilla's seed-based slime-chunk determination, so ON is emulated by
 * plugin-driven spawn attempts (see SlimeChunkEngine).
 * OFF: treat the chunk as a non-slime chunk; natural slime spawns in it
 * are cancelled.
 * AUTO is represented by the absence of an override.
 */
record SlimeChunkOverride(UUID worldUuid, String worldName, int chunkX, int chunkZ, Mode mode) {

    enum Mode {
        ON, OFF
    }

    /**
     * Supported chunk-coordinate range (R08): the same bound is enforced
     * when an override is registered by command and when zones.yml is
     * loaded, so a file the plugin wrote can never fail its own reload.
     * 30,000,000 blocks / 16 = 1,875,000 chunks.
     */
    static final int MAX_CHUNK_COORD = Zone.MAX_HORIZONTAL / 16;

    static boolean isValidChunkCoord(int chunkX, int chunkZ) {
        return Math.abs((long) chunkX) <= MAX_CHUNK_COORD
                && Math.abs((long) chunkZ) <= MAX_CHUNK_COORD;
    }

    record Key(UUID worldUuid, int chunkX, int chunkZ) {
    }

    Key key() {
        return new Key(worldUuid, chunkX, chunkZ);
    }
}
