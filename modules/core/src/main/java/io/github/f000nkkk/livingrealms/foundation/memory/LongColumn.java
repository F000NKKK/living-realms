package io.github.f000nkkk.livingrealms.foundation.memory;

public interface LongColumn {
    int length();
    long byteSize();
    long get(int index);
    void set(int index, long value);
}
