package org.nodora;

import java.lang.ref.PhantomReference;
import java.lang.ref.ReferenceQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;

/**
 * Owns the native side of an {@link Engine} or {@link Evaluator} and releases it
 * exactly once: either explicitly, or after its owner was garbage collected
 * without being closed. Abandoned handles are reclaimed when another handle is
 * created or released, which avoids a background thread (java.lang.ref.Cleaner
 * needs Java 9).
 */
final class NativeHandle extends PhantomReference<Object> {
    private static final ReferenceQueue<Object> QUEUE = new ReferenceQueue<>();

    // Keeps the phantom references themselves reachable. Removal from this set
    // decides which caller releases the handle.
    private static final Set<NativeHandle> LIVE = ConcurrentHashMap.newKeySet();

    private final long id;
    private final LongConsumer destroy;

    /** {@code destroy} must not refer to {@code owner}. */
    NativeHandle(Object owner, long id, LongConsumer destroy) {
        super(owner, QUEUE);
        this.id = id;
        this.destroy = destroy;
        LIVE.add(this);
        reclaimAbandoned();
    }

    long id() {
        return id;
    }

    boolean isReleased() {
        return !LIVE.contains(this);
    }

    void release() {
        if (LIVE.remove(this)) {
            clear();
            destroy.accept(id);
        }
        reclaimAbandoned();
    }

    static int liveCount() {
        return LIVE.size();
    }

    private static void reclaimAbandoned() {
        NativeHandle handle;
        while ((handle = (NativeHandle) QUEUE.poll()) != null) {
            if (LIVE.remove(handle)) {
                handle.destroy.accept(handle.id);
            }
        }
    }
}
