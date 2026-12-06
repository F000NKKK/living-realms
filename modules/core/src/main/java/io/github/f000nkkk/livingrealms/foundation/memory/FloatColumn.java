package io.github.f000nkkk.livingrealms.foundation.memory;

public interface FloatColumn {
    int length();
    long byteSize();
    float get(int index);
    void set(int index, float value);
}
