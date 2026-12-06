package io.github.f000nkkk.livingrealms.foundation.memory;

public interface DoubleColumn {
    int length();
    long byteSize();
    double get(int index);
    void set(int index, double value);
}
