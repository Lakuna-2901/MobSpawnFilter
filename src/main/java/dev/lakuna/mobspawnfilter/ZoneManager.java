package dev.lakuna.mobspawnfilter;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Live state (zones + slime-chunk overrides) plus the write-safety rules
 * around it, separated from the plugin class so R01–R03 behaviour can be
 * unit tested.
 *
 * Rules:
 * - R01: after a failed reload, writes are suspended. Commits (including
 *   chunk-override changes) and auto-UUID-binding saves are refused so the
 *   corrupt file on disk can never be overwritten; existing zones and
 *   overrides stay live for spawn suppression and read-only commands. A
 *   successful reload clears the suspension.
 * - R02: saves go through {@link ZoneStore} (atomic move only); a failed
 *   save leaves both the file and the live state untouched.
 * - R03: UUID binding candidates are persisted first and applied to live
 *   state only after the save succeeds. On failure zones stay unbound.
 */
final class ZoneManager {

    /** Thrown when a write is attempted while persistence is suspended (R01). */
    static final class WritesSuspendedException extends Exception {
        WritesSuspendedException() {
            super("writes are suspended after a failed reload");
        }
    }

    enum ReconcileOutcome {
        /** Nothing to bind/refresh. */
        UNCHANGED,
        /** Candidate persisted and applied. */
        APPLIED,
        /** Save failed; live state unchanged (zones stay unbound). */
        SAVE_FAILED,
        /** Writes suspended (R01); binding not attempted. */
        SUSPENDED
    }

    record ReloadOutcome(boolean success, boolean bindingDeferred, String error) {
        static ReloadOutcome ok(boolean bindingDeferred) {
            return new ReloadOutcome(true, bindingDeferred, null);
        }

        static ReloadOutcome failed(String error) {
            return new ReloadOutcome(false, false, error);
        }
    }

    private final File file;
    private final ZoneStore.FileMover mover;
    private ZoneStore.State state;
    private boolean writesSuspended;

    ZoneManager(File file, ZoneStore.State initial) {
        this(file, initial, ZoneStore.ATOMIC_MOVER);
    }

    ZoneManager(File file, ZoneStore.State initial, ZoneStore.FileMover mover) {
        this.file = file;
        this.state = copy(initial);
        this.mover = mover;
    }

    private static ZoneStore.State copy(ZoneStore.State s) {
        return new ZoneStore.State(new LinkedHashMap<>(s.zones()),
                new LinkedHashMap<>(s.overrides()));
    }

    Map<String, Zone> zones() {
        return state.zones();
    }

    Map<SlimeChunkOverride.Key, SlimeChunkOverride> overrides() {
        return state.overrides();
    }

    ZoneStore.State state() {
        return state;
    }

    boolean writesSuspended() {
        return writesSuspended;
    }

    /**
     * Transactional write: persists {@code next} and swaps live state only
     * on success. Refused outright while writes are suspended (R01).
     */
    void commit(ZoneStore.State next) throws IOException, WritesSuspendedException {
        if (writesSuspended) {
            throw new WritesSuspendedException();
        }
        ZoneStore.save(file, next, mover);
        state = copy(next);
    }

    /**
     * Reloads zones.yml. On failure: live state is kept, the file is not
     * touched, and writes become suspended (R01). On success: suspension
     * clears, the loaded state becomes live, and any legacy/schema
     * migration / UUID binding is persisted first and applied only if
     * that save succeeds (R03); if the save fails the loaded (unbound)
     * state is live and {@code bindingDeferred} is set.
     */
    ReloadOutcome reload(Collection<ZoneStore.WorldRef> loadedWorlds) {
        ZoneStore.LoadResult loaded;
        try {
            loaded = ZoneStore.load(file);
        } catch (ZoneStore.ZoneStoreException e) {
            writesSuspended = true;
            return ReloadOutcome.failed(e.getMessage());
        }
        writesSuspended = false;
        boolean deferred = applyLoaded(loaded, loadedWorlds);
        return ReloadOutcome.ok(deferred);
    }

    /**
     * Startup path after the initial load (which the caller has already
     * validated; corrupt startup disables the plugin before this point).
     * Same migration/binding persistence rules as reload.
     *
     * @return true if migration/binding persistence was deferred by a
     *         save failure
     */
    boolean initialize(ZoneStore.LoadResult loaded, Collection<ZoneStore.WorldRef> loadedWorlds) {
        return applyLoaded(loaded, loadedWorlds);
    }

    private boolean applyLoaded(ZoneStore.LoadResult loaded,
                                Collection<ZoneStore.WorldRef> loadedWorlds) {
        ZoneStore.State base = copy(loaded.state());
        ZoneStore.ReconcileResult reconciled = ZoneStore.reconcile(base.zones(), loadedWorlds);
        if (!reconciled.changed() && !loaded.legacyFormat()) {
            state = base;
            return false;
        }
        ZoneStore.State candidate = new ZoneStore.State(
                new LinkedHashMap<>(reconciled.zones()), new LinkedHashMap<>(base.overrides()));
        try {
            ZoneStore.save(file, candidate, mover);
            state = candidate;
            return false;
        } catch (IOException e) {
            // Migration (blocked={SLIME}, schema bump) is deterministic and
            // safe in memory; UUID binding is not applied until persisted
            // (R03).
            state = base;
            return true;
        }
    }

    /**
     * World-load binding: computes candidates, persists them, and only
     * then applies them (R03). Refused while writes are suspended (R01).
     */
    ReconcileOutcome reconcileAndPersist(Collection<ZoneStore.WorldRef> loadedWorlds) {
        if (writesSuspended) {
            return ReconcileOutcome.SUSPENDED;
        }
        ZoneStore.ReconcileResult result = ZoneStore.reconcile(state.zones(), loadedWorlds);
        if (!result.changed()) {
            return ReconcileOutcome.UNCHANGED;
        }
        ZoneStore.State candidate = new ZoneStore.State(
                new LinkedHashMap<>(result.zones()), new LinkedHashMap<>(state.overrides()));
        try {
            ZoneStore.save(file, candidate, mover);
        } catch (IOException e) {
            return ReconcileOutcome.SAVE_FAILED;
        }
        state = candidate;
        return ReconcileOutcome.APPLIED;
    }
}
