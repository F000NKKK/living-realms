package io.github.f000nkkk.livingrealms.foundation.memory;

public interface ByteColumn {

    int length();

    long byteSize();

    byte get(int index);

    void set(int index, byte value);
}
