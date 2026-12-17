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

    record Key(UUID worldUuid, int chunkX, int chunkZ) {
    }

    Key key() {
        return new Key(worldUuid, chunkX, chunkZ);
    }
}
