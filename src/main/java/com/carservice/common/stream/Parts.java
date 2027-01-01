package com.carservice.common.stream;

import java.util.AbstractCollection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * Rows that are read while somebody goes through them, some at a time, and forgotten afterwards. So an answer can have
 * any number of them in the memory of a few.
 */
public final class Parts<T> extends AbstractCollection<T> {

    private final List<UUID> ids;
    private final int atOnce;
    private final Function<List<UUID>, List<T>> read;

    /** @param read keeps the order of the ids, and leaves out what is no longer there */
    public Parts(List<UUID> ids, int atOnce, Function<List<UUID>, List<T>> read) {
        this.ids = ids;
        this.atOnce = atOnce;
        this.read = read;
    }

    @Override
    public Iterator<T> iterator() {
        return new Iterator<>() {

            private int next;
            private Iterator<T> part = Collections.emptyIterator();

            @Override
            public boolean hasNext() {
                while (!part.hasNext() && next < ids.size()) {
                    int end = Math.min(next + atOnce, ids.size());
                    part = read.apply(ids.subList(next, end)).iterator();
                    next = end;
                }
                return part.hasNext();
            }

            @Override
            public T next() {
                // Throws if there is none, as it should.
                hasNext();
                return part.next();
            }
        };
    }

    /** At the beginning. Some may be gone when their turn comes. */
    @Override
    public int size() {
        return ids.size();
    }
}
