package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenBirthEventTest {
    private static final UUID HOME = new UUID(1, 2), MOTHER = new UUID(3, 4),
            FATHER = new UUID(5, 6), CHILD = new UUID(7, 8);

    @Test
    void canonicalIdentityAndExactDueDay() {
        var event = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 9);
        assertEquals(event, CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 9));
        assertEquals(289, event.dueDay());
        assertFalse(event.isDue(288));
        assertTrue(event.isDue(289));
        assertTrue(event.isDue(290));
        assertNotEquals(event.id(), CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 10).id());
        assertNotEquals(event.id(), CitizenBirthEvent.schedule(HOME, FATHER, MOTHER, 9).id());
        assertNotEquals(event.id(), CitizenBirthEvent.schedule(CHILD, MOTHER, FATHER, 9).id());
        assertEquals(new CitizenBirthEvent(CHILD, HOME, MOTHER, FATHER, 0, 280).id(), CHILD);
    }

    @Test
    void rejectsInvalidIdentitiesAndIntervals() {
        assertThrows(IllegalArgumentException.class, () -> new CitizenBirthEvent(CHILD, HOME, MOTHER, MOTHER, 0, 280));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBirthEvent(MOTHER, HOME, MOTHER, FATHER, 0, 280));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBirthEvent(FATHER, HOME, MOTHER, FATHER, 0, 280));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBirthEvent(CHILD, HOME, MOTHER, FATHER, -1, 279));
        assertThrows(IllegalArgumentException.class, () -> new CitizenBirthEvent(CHILD, HOME, MOTHER, FATHER, 0, 279));
        assertThrows(ArithmeticException.class, () -> CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, Long.MAX_VALUE));
        assertThrows(NullPointerException.class, () -> CitizenBirthEvent.schedule(null, MOTHER, FATHER, 0));
        assertThrows(NullPointerException.class, () -> CitizenBirthEvent.schedule(HOME, null, FATHER, 0));
        assertThrows(NullPointerException.class, () -> CitizenBirthEvent.schedule(HOME, MOTHER, null, 0));
        assertThrows(NullPointerException.class, () -> new CitizenBirthEvent(null, HOME, MOTHER, FATHER, 0, 280));
        assertThrows(NullPointerException.class, () -> new CitizenBirthEvent(CHILD, null, MOTHER, FATHER, 0, 280));
        assertThrows(NullPointerException.class, () -> new CitizenBirthEvent(CHILD, HOME, null, FATHER, 0, 280));
        assertThrows(NullPointerException.class, () -> new CitizenBirthEvent(CHILD, HOME, MOTHER, null, 0, 280));
    }
}
