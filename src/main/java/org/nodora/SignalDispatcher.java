package org.nodora;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Routes the signals emitted by an evaluation to handlers subscribed by signal
 * name, so callers can react to specific signals without hand-rolling a switch
 * over {@link EvaluationResult#getEmittedSignals()}.
 *
 * <p>A dispatcher is reusable across evaluations: register handlers once, then
 * call {@link #dispatch(EvaluationResult)} for each result. Handlers run
 * synchronously in registration order; name-specific handlers run before
 * catch-all handlers registered with {@link #onAny(Consumer)}. An exception
 * thrown by a handler stops the dispatch and propagates to the caller.
 *
 * <p>Dispatchers are thread-safe.
 *
 * <p>Dispatch is intentionally synchronous. A signal decides the
 * <em>decision</em> path (evaluation outputs are already returned before you
 * dispatch) so handlers should stay fast. For a slow or best-effort effect
 * (sending an email, calling a webhook), have the handler hand the work off to a
 * queue or outbox and return immediately, rather than blocking here.
 */
public final class SignalDispatcher {
    // Copy-on-write, so a handler may unsubscribe during dispatch.
    private final Map<String, List<Entry>> handlers = new ConcurrentHashMap<>();
    private final List<Entry> anyHandlers = new CopyOnWriteArrayList<>();

    /** Removes a handler from its dispatcher when closed. */
    public interface Subscription extends AutoCloseable {
        /** Unsubscribes. Closing more than once has no effect. */
        @Override
        void close();
    }

    /**
     * Subscribes {@code handler} to signals named {@code name}.
     *
     * @return a token that removes this subscription when closed, so you can
     *     unsubscribe without keeping a reference to the handler
     */
    public Subscription on(String name, Consumer<? super EmittedSignal> handler) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(handler, "handler");
        return subscribe(handlers.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>()), handler);
    }

    /**
     * Subscribes {@code handler} to every emitted signal, regardless of name.
     * Useful for logging, tracing, or a default branch.
     *
     * @return a token that removes this subscription when closed
     */
    public Subscription onAny(Consumer<? super EmittedSignal> handler) {
        Objects.requireNonNull(handler, "handler");
        return subscribe(anyHandlers, handler);
    }

    /**
     * Delivers each signal in {@code result} to its subscribed handlers, in
     * emission order.
     *
     * @return the number of handler invocations that ran
     */
    public int dispatch(EvaluationResult result) {
        Objects.requireNonNull(result, "result");

        int handled = 0;
        for (EmittedSignal signal : result.getEmittedSignals()) {
            List<Entry> named = signal.getName() == null ? null : handlers.get(signal.getName());
            if (named != null) {
                handled += deliver(named, signal);
            }
            handled += deliver(anyHandlers, signal);
        }
        return handled;
    }

    private static int deliver(List<Entry> entries, EmittedSignal signal) {
        int handled = 0;
        for (Entry entry : entries) {
            entry.handler.accept(signal);
            handled++;
        }
        return handled;
    }

    private static Subscription subscribe(List<Entry> list, Consumer<? super EmittedSignal> handler) {
        Entry entry = new Entry(handler);
        list.add(entry);
        return () -> list.remove(entry);
    }

    // Identity wrapper: the same handler may be subscribed more than once, and
    // each token must remove exactly its own subscription.
    private static final class Entry {
        final Consumer<? super EmittedSignal> handler;

        Entry(Consumer<? super EmittedSignal> handler) {
            this.handler = handler;
        }
    }
}
