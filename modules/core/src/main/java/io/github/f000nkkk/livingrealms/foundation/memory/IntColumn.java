package io.github.f000nkkk.livingrealms.foundation.memory;

/** Borrowed primitive column; lifetime belongs to its owning scope. */
public interface IntColumn {

    int length();

    long byteSize();

    int get(int index);

    void set(int index, int value);
}
