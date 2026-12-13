package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftFoodRationsTest {
    private static final UUID ID = new UUID(0, 1);
    private static final UUID OWNER = new UUID(0, 2);
    private static final BlockPoint FIRST = new BlockPoint(3, 64, 4);
    private static final BlockPoint SECOND = new BlockPoint(5, 64, 4);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(32, 80, 32));
    private static final Settlement SETTLEMENT = new Settlement(ID, OWNER,
            new NamespacedId("minecraft", "overworld"), PLOT, new Revision(1));

    @Test
    void persistsDailyShortageAndDoesNotRepeatRecordedDay() {
        var ledger = new MinecraftFoodRations();
        assertNull(ledger.get(ID));
        assertFalse(ledger.due(null, 1));
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var first = ledger.get(ID);
        assertTrue(first.matches(SETTLEMENT, FIRST));
        assertFalse(first.matches(SETTLEMENT, SECOND));
        assertTrue(ledger.due(first, 9));
        ledger.record(first, 9, 12, 8);
        assertFalse(ledger.due(first, 10));
        var encoded = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
        var restored = MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var receipt = restored.get(ID);
        assertEquals(9, receipt.day());
        assertEquals(12, receipt.demand());
        assertEquals(8, receipt.consumed());
        assertFalse(restored.due(receipt, 9));
        assertFalse(restored.due(receipt, 8));
        assertTrue(restored.due(receipt, 10));
        assertThrows(IllegalArgumentException.class, () -> restored.record(receipt, 9, 12, 8));
        assertThrows(IllegalArgumentException.class, () -> restored.record(receipt, 10, 12, 13));
        assertTrue(restored.enable(SETTLEMENT, SECOND));
        var moved = restored.get(ID);
        assertTrue(moved.matches(SETTLEMENT, SECOND));
        assertFalse(restored.due(moved, 9));
        assertTrue(restored.due(moved, 10));
        restored.record(moved, 10, 12, 0);
        assertEquals(0, restored.get(ID).consumed());
    }

    @Test
    void rejectsDuplicateSavedReceipts() {
        var ledger = new MinecraftFoodRations();
        assertTrue(ledger.enable(SETTLEMENT, FIRST));
        var encoded = MinecraftFoodRations.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow().getAsJsonObject();
        var entries = encoded.getAsJsonArray("rations");
        entries.add(entries.get(0).deepCopy());
        assertTrue(MinecraftFoodRations.CODEC.parse(JsonOps.INSTANCE, encoded).error().isPresent());
    }
}
