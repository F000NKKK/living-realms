package io.github.f000nkkk.livingrealms.foundation.memory;

public interface ShortColumn {

    int length();

    long byteSize();

    short get(int index);

    void set(int index, short value);
}
