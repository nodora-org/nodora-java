package org.nodora;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.jna.Pointer;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * The custom functions of an {@link Engine}, shared with its evaluators.
 *
 * <p>The native side identifies functions by id. Ids are resolved through weak
 * references, so functions live as long as their engine or any of its evaluators,
 * and a function that refers to its own engine does not keep it alive.
 */
final class FunctionTable {
    /** The one native callback, for all functions. Must never be collected. */
    static final NativeMethods.HostFn CALLBACK = FunctionTable::invoke;

    private static final AtomicLong NEXT_ID = new AtomicLong();
    private static final Map<Long, Ref> BY_ID = new ConcurrentHashMap<>();
    private static final ReferenceQueue<Entry> QUEUE = new ReferenceQueue<>();

    // What the function called last on this thread threw, until the evaluation that
    // called it has failed because of it.
    private static final ThreadLocal<Throwable> FAILURE = new ThreadLocal<>();

    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();

    long add(HostFunction function) {
        reclaimAbandoned();
        long id = NEXT_ID.incrementAndGet();
        Entry entry = new Entry(function);
        entries.put(id, entry);
        BY_ID.put(id, new Ref(id, entry));
        return id;
    }

    void remove(long id) {
        entries.remove(id);
        BY_ID.remove(id);
    }

    static int liveCount() {
        reclaimAbandoned();
        return BY_ID.size();
    }

    /** Runs an evaluation, adding to its exception what a function threw. */
    static <T> T withFailures(Supplier<T> evaluation) {
        try {
            return evaluation.get();
        } catch (NodoraException e) {
            Throwable failure = FAILURE.get();
            if (failure == null || e.getCause() != null) {
                throw e;
            }
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            throw new NodoraException(e.getMessage(), failure);
        } finally {
            FAILURE.remove();
        }
    }

    // Nothing may be thrown from here: the caller is native code.
    private static Pointer invoke(long id, Pointer args) {
        try {
            try {
                Ref ref = BY_ID.get(id);
                Entry entry = ref == null ? null : ref.get();
                if (entry == null) {
                    return allocate("{\"error\":\"function is no longer available\"}");
                }
                JsonNode json = Json.parse(args.getString(0, "UTF-8"));
                Object result = entry.function.call(new Arguments(json));
                return allocate(result == HostFunction.UNDEFINED
                        ? "{}"
                        : Json.write(Collections.singletonMap("data", result)));
            } catch (Throwable t) {
                FAILURE.set(t);
                String message = t.getMessage() == null ? t.getClass().getName() : t.getMessage();
                return allocate(Json.write(Collections.singletonMap("error", message)));
            }
        } catch (Throwable t) {
            return null; // reported by the engine
        }
    }

    private static Pointer allocate(String json) {
        byte[] bytes = NativeMethods.toCString(json);
        Pointer p = NativeMethods.NodoraAlloc(bytes.length);
        if (p != null) {
            p.write(0, bytes, 0, bytes.length);
        }
        return p;
    }

    private static void reclaimAbandoned() {
        Ref ref;
        while ((ref = (Ref) QUEUE.poll()) != null) {
            BY_ID.remove(ref.id, ref);
        }
    }

    // Functions are wrapped because a lambda that captures nothing is a singleton,
    // which is never collected.
    private static final class Entry {
        final HostFunction function;

        Entry(HostFunction function) {
            this.function = function;
        }
    }

    private static final class Ref extends WeakReference<Entry> {
        final long id;

        Ref(long id, Entry entry) {
            super(entry, QUEUE);
            this.id = id;
        }
    }
}
