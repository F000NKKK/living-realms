package io.github.f000nkkk.livingrealms.platform.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyRenderScopeTest {
    private static final String CONNECTION = new String("connection");
    private static final String WORLD = new String("world");
    private static final String TARGET = new String("target");
    private static final String COLOR = new String("color");
    private static final String DEPTH = new String("depth");
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;

    private static SurveyRenderScope scope(Object connection, Object world, Object target,
            Object color, Object depth, int width, int height) {
        return new SurveyRenderScope(connection, world, target, color, depth, width, height);
    }

    @Test
    void allForeignIdentitiesAndDimensionsMustMatch() {
        var current = scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,WIDTH,HEIGHT);
        assertTrue(current.matches(scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,WIDTH,HEIGHT)));
        for (var replacement : new SurveyRenderScope[]{
                scope(new String(CONNECTION),WORLD,TARGET,COLOR,DEPTH,WIDTH,HEIGHT),
                scope(CONNECTION,new String(WORLD),TARGET,COLOR,DEPTH,WIDTH,HEIGHT),
                scope(CONNECTION,WORLD,new String(TARGET),COLOR,DEPTH,WIDTH,HEIGHT),
                scope(CONNECTION,WORLD,TARGET,new String(COLOR),DEPTH,WIDTH,HEIGHT),
                scope(CONNECTION,WORLD,TARGET,COLOR,new String(DEPTH),WIDTH,HEIGHT)}) {
            assertEquals(current,replacement);
            assertFalse(current.matches(replacement));
        }
        assertFalse(current.matches(scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,WIDTH+1,HEIGHT)));
        assertFalse(current.matches(scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,WIDTH,HEIGHT+1)));
        assertThrows(NullPointerException.class, () -> current.matches(null));
    }

    @Test
    void invalidTrustedScopeCannotBeCreated() {
        assertThrows(NullPointerException.class, () -> scope(null,WORLD,TARGET,COLOR,DEPTH,WIDTH,HEIGHT));
        assertThrows(NullPointerException.class, () -> scope(CONNECTION,null,TARGET,COLOR,DEPTH,WIDTH,HEIGHT));
        assertThrows(NullPointerException.class, () -> scope(CONNECTION,WORLD,null,COLOR,DEPTH,WIDTH,HEIGHT));
        assertThrows(NullPointerException.class, () -> scope(CONNECTION,WORLD,TARGET,null,DEPTH,WIDTH,HEIGHT));
        assertThrows(NullPointerException.class, () -> scope(CONNECTION,WORLD,TARGET,COLOR,null,WIDTH,HEIGHT));
        assertThrows(IllegalArgumentException.class, () -> scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,0,HEIGHT));
        assertThrows(IllegalArgumentException.class, () -> scope(CONNECTION,WORLD,TARGET,COLOR,DEPTH,WIDTH,-1));
    }
}
