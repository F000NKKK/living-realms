package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;

/** Fixed-size, owner-confined bit mask backed by an LRMS arena column. */
public final class PrimitiveBitSet {

    public static final int NO_BIT = -1;
    private static final int WORD_SHIFT = 6;
    private static final int WORD_MASK = Long.SIZE - 1;

    private final LongColumn words;
    private final int size;

    private PrimitiveBitSet(LongColumn words, int size) {
        this.words = words;
        this.size = size;
    }

    public static Result<PrimitiveBitSet, ScratchError> allocate(ArenaStorage arena, int size) {
        requireNonNull(arena);
        if (size <= 0) {
            return err(new InvalidScratchRequest(size, Long.BYTES));
        }
        int count = (int) (((long) size + WORD_MASK) >>> WORD_SHIFT);
        return arena.allocateLongColumn(count).map(words -> new PrimitiveBitSet(words, size));
    }

    public int size() {
        return size;
    }

    public long byteSize() {
        return words.byteSize();
    }

    public boolean get(int index) {
        checkIndex(index, size);
        return (words.get(index >>> WORD_SHIFT) & mask(index)) != 0;
    }

    public void set(int index) {
        checkIndex(index, size);
        int word = index >>> WORD_SHIFT;
        words.set(word, words.get(word) | mask(index));
    }

    public void clear(int index) {
        checkIndex(index, size);
        int word = index >>> WORD_SHIFT;
        words.set(word, words.get(word) & ~mask(index));
    }

    public void flip(int index) {
        checkIndex(index, size);
        int word = index >>> WORD_SHIFT;
        words.set(word, words.get(word) ^ mask(index));
    }

    public void clearAll() {
        for (int i = 0; i < words.length(); i++) {
            words.set(i, 0L);
        }
    }

    public void setAll() {
        int last = words.length() - 1;
        for (int i = 0; i < last; i++) {
            words.set(i, -1L);
        }
        words.set(last, -1L >>> ((-size) & WORD_MASK));
    }

    public int cardinality() {
        int count = 0;
        for (int i = 0; i < words.length(); i++) {
            count += Long.bitCount(words.get(i));
        }
        return count;
    }

    /** Returns the next set bit at or after from, or NO_BIT. size is a valid exhausted cursor. */
    public int nextSetBit(int from) {
        if (from < 0 || from > size) {
            throw new IndexOutOfBoundsException(from);
        }
        // Check the backing lifetime even for an exhausted cursor.
        int wordIndex = from >>> WORD_SHIFT;
        long word = words.get(Math.min(wordIndex, words.length() - 1));
        if (from == size) {
            return NO_BIT;
        }
        word &= -1L << (from & WORD_MASK);
        while (true) {
            if (word != 0) {
                return (wordIndex << WORD_SHIFT) + Long.numberOfTrailingZeros(word);
            }
            wordIndex++;
            if (wordIndex == words.length()) {
                return NO_BIT;
            }
            word = words.get(wordIndex);
        }
    }

    public void and(PrimitiveBitSet other) {
        checkCompatible(other);
        for (int i = 0; i < words.length(); i++) {
            words.set(i, words.get(i) & other.words.get(i));
        }
    }

    public void or(PrimitiveBitSet other) {
        checkCompatible(other);
        for (int i = 0; i < words.length(); i++) {
            words.set(i, words.get(i) | other.words.get(i));
        }
    }

    public void xor(PrimitiveBitSet other) {
        checkCompatible(other);
        for (int i = 0; i < words.length(); i++) {
            words.set(i, words.get(i) ^ other.words.get(i));
        }
    }

    public void andNot(PrimitiveBitSet other) {
        checkCompatible(other);
        for (int i = 0; i < words.length(); i++) {
            words.set(i, words.get(i) & ~other.words.get(i));
        }
    }

    public boolean intersects(PrimitiveBitSet other) {
        checkCompatible(other);
        for (int i = 0; i < words.length(); i++) {
            if ((words.get(i) & other.words.get(i)) != 0) {
                return true;
            }
        }
        return false;
    }

    private void checkCompatible(PrimitiveBitSet other) {
        requireNonNull(other);
        if (size != other.size) {
            throw new IllegalArgumentException("Bit mask sizes differ");
        }
        // Validate both owners/lifetimes before modifying any word.
        words.get(0);
        other.words.get(0);
    }

    private static long mask(int index) {
        return 1L << (index & WORD_MASK);
    }
}
