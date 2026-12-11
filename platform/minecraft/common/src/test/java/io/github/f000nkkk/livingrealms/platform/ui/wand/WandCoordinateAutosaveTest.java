package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.CornerOrder;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateAutosaveTest {
    private static final UUID FIRST_TICKET = new UUID(0, 1);
    private static final UUID SECOND_TICKET = new UUID(0, 2);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final NamespacedId HOUSE = new NamespacedId("test", "house");
    private static final BlockPoint A = new BlockPoint(0, 20, 2);
    private static final BlockPoint B = new BlockPoint(5, 25, 7);
    private static final BlockPoint C = new BlockPoint(1, 21, 3);
    private static final Cuboid OLD = Cuboid.between(A, B);
    private static final Cuboid UPDATED = Cuboid.between(B, C);
    private static final WandUiAction.Coordinates EDIT = new WandUiAction.Coordinates(B, C);
    private static final WandUiAction.Coordinates ORIGINAL = new WandUiAction.Coordinates(A, B);
    private static final WandUiState.Target TARGET = new WandUiState.Target(new UUID(1, 1), ROAD, OLD,
            Revision.INITIAL, Revision.INITIAL, Revision.INITIAL);
    private static final WandUiState.Draft DRAFT = new WandUiState.Draft(ROAD, OLD);

    private static WandUiState create(UUID ticket, Cuboid selection, boolean complete, CornerOrder order,
            NamespacedId dimension, NamespacedId type, RealmWandMode mode, Option<WandUiState.Draft> draft,
            Option<WandUiState.Target> target) {
        return new WandUiState(ticket, dimension, mode, type, List.of(ROAD, HOUSE), List.of(),
                some(selection), complete, target, draft, false, order);
    }

    private static WandUiState selection(UUID ticket, Cuboid area, boolean complete, CornerOrder order) {
        return create(ticket, area, complete, order, WORLD, ROAD, RealmWandMode.CREATE, none(), none());
    }

    private static WandUiState edit(UUID ticket, Cuboid selection, boolean complete, CornerOrder order,
            WandUiState.Draft draft, WandUiState.Target target) {
        return create(ticket, selection, complete, order, WORLD, ROAD, RealmWandMode.EDIT, some(draft), some(target));
    }

    @Test
    void debouncesValidEditsButNeverSendsBaselineOrWhileBlocked() {
        var starting = selection(FIRST_TICKET, OLD, true, CornerOrder.NORMAL);
        var autosave = new WandCoordinateAutosave(starting);
        assertEquals(WORLD, autosave.dimension());
        assertTrue(autosave.accept(starting));
        assertEquals(WandCoordinateAutosave.Status.CLEAN, autosave.status());
        assertTrue(autosave.poll(some(ORIGINAL), true).isNone());
        for (int i = 0; i < 6; i++) assertTrue(autosave.poll(some(EDIT), false).isNone());
        assertEquals(WandCoordinateAutosave.Status.EDITING, autosave.status());
        assertTrue(autosave.poll(some(ORIGINAL), false).isNone());
        assertEquals(WandCoordinateAutosave.Status.CLEAN, autosave.status());
        for (int i = 0; i < 6; i++) assertTrue(autosave.poll(some(EDIT), false).isNone());
        assertTrue(autosave.poll(none(), false).isNone());
        for (int i = 0; i < 6; i++) assertTrue(autosave.poll(some(EDIT), false).isNone());
        assertEquals(some(EDIT), autosave.poll(some(EDIT), false));
        assertEquals(WandCoordinateAutosave.Status.WAITING, autosave.status());
        assertTrue(autosave.poll(some(ORIGINAL), true).isNone());
        assertTrue(autosave.accept(starting));
        assertFalse(autosave.accept(selection(FIRST_TICKET, UPDATED, true, CornerOrder.XYZ)));
        assertTrue(autosave.accept(selection(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ)));
        assertEquals(WandCoordinateAutosave.Status.APPLIED, autosave.status());
        assertTrue(autosave.poll(some(EDIT), true).isNone());
        assertEquals(some(ORIGINAL), autosave.poll(some(ORIGINAL), true));
    }

    @Test
    void anUnchangedRefusalDoesNotRetryAndAWrongPairDoesNotRebase() {
        var source = selection(FIRST_TICKET, OLD, true, CornerOrder.NORMAL);
        var renewed = selection(SECOND_TICKET, OLD, true, CornerOrder.NORMAL);
        var autosave = new WandCoordinateAutosave(source);
        assertFalse(autosave.accept(selection(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ)));
        assertEquals(some(EDIT), autosave.poll(some(EDIT), true));
        assertFalse(autosave.accept(selection(SECOND_TICKET, UPDATED, true, CornerOrder.NORMAL)));
        assertFalse(autosave.accept(selection(SECOND_TICKET, UPDATED, false, CornerOrder.XYZ)));
        assertTrue(autosave.accept(renewed));
        assertEquals(WandCoordinateAutosave.Status.FAILED, autosave.status());
        assertTrue(autosave.poll(none(), false).isNone());
        assertTrue(autosave.poll(some(EDIT), true).isNone());
        var changed = new WandUiAction.Coordinates(A, C);
        assertEquals(some(changed), autosave.poll(some(changed), true));
        autosave.failed();
        assertTrue(autosave.poll(some(changed), true).isNone());
    }

    @Test
    void editReadbackRequiresIdenticalTargetAndOtherScopeVariables() {
        var source = edit(FIRST_TICKET, OLD, true, CornerOrder.NORMAL, DRAFT, TARGET);
        var accepted = new WandUiState.Draft(ROAD, UPDATED);
        var autosave = new WandCoordinateAutosave(source);
        assertEquals(some(EDIT), autosave.poll(some(EDIT), true));
        assertFalse(autosave.accept(create(SECOND_TICKET, OLD, true, CornerOrder.XYZ,
                new NamespacedId("test", "nether"), ROAD, RealmWandMode.EDIT, some(accepted), some(TARGET))));
        assertFalse(autosave.accept(create(SECOND_TICKET, OLD, true, CornerOrder.XYZ,
                WORLD, HOUSE, RealmWandMode.EDIT, some(accepted), some(TARGET))));
        var movedTarget = new WandUiState.Target(TARGET.id(), ROAD, OLD,
                new Revision(2), Revision.INITIAL, Revision.INITIAL);
        assertFalse(autosave.accept(edit(SECOND_TICKET, OLD, true, CornerOrder.XYZ, accepted, movedTarget)));
        assertFalse(autosave.accept(edit(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ, accepted, TARGET)));
        assertFalse(autosave.accept(edit(SECOND_TICKET, OLD, false, CornerOrder.XYZ, accepted, TARGET)));
        assertFalse(autosave.accept(edit(SECOND_TICKET, OLD, true, CornerOrder.XYZ,
                new WandUiState.Draft(HOUSE, UPDATED), TARGET)));
        assertFalse(autosave.accept(selection(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ)));
        var view = create(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ,
                WORLD, ROAD, RealmWandMode.VIEW, none(), none());
        assertFalse(autosave.accept(view));
        assertThrows(IllegalArgumentException.class, () -> new WandCoordinateAutosave(view));
        assertTrue(autosave.accept(edit(SECOND_TICKET, OLD, true, CornerOrder.XYZ, accepted, TARGET)));
        assertEquals(WandCoordinateAutosave.Status.APPLIED, autosave.status());
    }

    @Test
    void creationCannotSilentlyRebaseAcrossInactiveDraftChanges() {
        var source = selection(FIRST_TICKET, OLD, true, CornerOrder.NORMAL);
        var autosave = new WandCoordinateAutosave(source);
        assertEquals(some(EDIT), autosave.poll(some(EDIT), true));
        assertFalse(autosave.accept(create(SECOND_TICKET, UPDATED, true, CornerOrder.XYZ,
                WORLD, ROAD, RealmWandMode.CREATE, some(DRAFT), none())));
    }
}
