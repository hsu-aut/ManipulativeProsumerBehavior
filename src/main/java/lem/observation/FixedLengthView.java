package lem.observation;

import java.util.AbstractList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Read-only view of the first {@code length} elements of an append-only store.
 *
 * <p>Why this class exists: a history snapshot must keep a fixed length t even while the
 * simulation keeps appending later slots to the same store, so that an agent can never see
 * slot t or later (no look-ahead). {@code ArrayList.subList} cannot be used for this, because
 * a sub-list becomes invalid (ConcurrentModificationException) once the backing list grows.
 * Copying the history for every slot would also work but costs O(t) per slot and agent.
 *
 * <p>Contract: the store is only ever appended to, existing elements are never replaced or
 * removed. All mutating methods of this view throw {@link UnsupportedOperationException}
 * (inherited from {@link AbstractList}). Not thread-safe, like the single-threaded simulation.
 */
final class FixedLengthView<E> extends AbstractList<E> implements RandomAccess {
    private final List<E> store;
    private final int length;

    FixedLengthView(List<E> store, int length) {
        this.store = Objects.requireNonNull(store, "store");
        if (length < 0 || length > store.size()) {
            throw new IllegalArgumentException("length must lie within [0, " + store.size() + "]; found " + length);
        }
        this.length = length;
    }

    @Override
    public E get(int index) {
        return store.get(Objects.checkIndex(index, length));
    }

    @Override
    public int size() {
        return length;
    }
}
