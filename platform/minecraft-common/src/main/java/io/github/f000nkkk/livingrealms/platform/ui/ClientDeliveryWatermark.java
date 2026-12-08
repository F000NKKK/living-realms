package io.github.f000nkkk.livingrealms.platform.ui;

/** Connection-owned, main-thread monotonic delivery admission. Scope close must not reset it. */
public final class ClientDeliveryWatermark {
    private long latest;

    public boolean accept(long sequence) {
        if (sequence <= latest) {
            return false;
        }
        latest = sequence;
        return true;
    }

    public void reset() {
        latest = 0;
    }
}
