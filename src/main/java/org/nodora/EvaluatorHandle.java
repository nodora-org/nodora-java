package org.nodora;

import java.lang.ref.PhantomReference;
import java.lang.ref.ReferenceQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the native side of an {@link Evaluator} and releases it exactly once:
 * either explicitly, or after the evaluator was garbage collected without being
 * closed. Abandoned handles are reclaimed when another evaluator is created or
 * closed, which avoids a background thread (java.lang.ref.Cleaner needs Java 9).
 */
final class EvaluatorHandle extends PhantomReference<Evaluator> {
    private static final ReferenceQueue<Evaluator> QUEUE = new ReferenceQueue<>();

    // Keeps the phantom references themselves reachable. Removal from this set
    // decides which caller releases the handle.
    private static final Set<EvaluatorHandle> LIVE = ConcurrentHashMap.newKeySet();

    private final long id;

    EvaluatorHandle(Evaluator owner, long id) {
        super(owner, QUEUE);
        this.id = id;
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
            NativeMethods.NodoraDestroyEvaluator(id);
        }
        reclaimAbandoned();
    }

    static int liveCount() {
        return LIVE.size();
    }

    private static void reclaimAbandoned() {
        EvaluatorHandle handle;
        while ((handle = (EvaluatorHandle) QUEUE.poll()) != null) {
            if (LIVE.remove(handle)) {
                NativeMethods.NodoraDestroyEvaluator(handle.id);
            }
        }
    }
}
