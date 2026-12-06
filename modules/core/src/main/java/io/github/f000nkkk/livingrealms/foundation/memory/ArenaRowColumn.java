package io.github.f000nkkk.livingrealms.foundation.memory;

/** Internal operations on a single row of an arena-owned primitive column. */
interface ArenaRowColumn {

    void clearRow(int row);

    void moveRow(int source, int destination);

    void copyTo(int source, ArenaRowColumn target, int destination);
}
