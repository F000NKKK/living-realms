package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MaterializedShelterTest {

    private static final NamespacedId STONE = id("minecraft", "stone");
    private static final NamespacedId ANDESITE = id("minecraft", "andesite");
    private static final NamespacedId DIORITE = id("minecraft", "diorite");
    private static final NamespacedId WOOD = id("minecraft", "oak_planks");
    private static final NamespacedId MINERAL = tag("material/mineral");
    private static final NamespacedId TIMBER = tag("material/wood");
    private static final NamespacedId RAW = tag("processing/raw_stone");
    private static final NamespacedId FLOOR = tag("construction/floor");
    private static final NamespacedId WALL = tag("construction/wall");
    private static final NamespacedId ROOF = tag("construction/roof");
    private static final MaterializedShelter.Preference ROCK = new MaterializedShelter.Preference(MINERAL, Set.of(RAW));
    private static final MaterializedShelter.Preference PLANKS = new MaterializedShelter.Preference(TIMBER, Set.of());
    private static final BlockPoint ORIGIN = new BlockPoint(3,64,-9);

    private static NamespacedId id(String ns, String path) { return new NamespacedId(ns, path); }
    private static NamespacedId tag(String path) { return id("livingrealms", path); }

    private static ShelterPlan shelter() {
        return ShelterPlan.create(ORIGIN,5,5,3,
                new Cuboid(ORIGIN,new BlockPoint(7,68,-5))).ok().toOptional().orElseThrow();
    }

    private static ConstructionPalette.Candidate rock(NamespacedId block, int count) {
        return new ConstructionPalette.Candidate(block,MINERAL,Set.of(RAW,FLOOR,WALL,ROOF),count,true);
    }

    private static ConstructionPalette.Candidate wood(int count) {
        return new ConstructionPalette.Candidate(WOOD,TIMBER,Set.of(FLOOR,WALL,ROOF),count,true);
    }

    @Test
    void wholeBuildingUsesSharedStockAndSeparateRoleFamilies() {
        var stock = List.of(rock(STONE,46),rock(ANDESITE,6),rock(DIORITE,5),wood(50));
        var plan = MaterializedShelter.create(shelter(),PLANKS,ROCK,PLANKS,stock).ok().toOptional().orElseThrow();
        var counts = new EnumMap<ShelterPlan.Role, Map<NamespacedId,Integer>>(ShelterPlan.Role.class);
        var points = new ArrayList<BlockPoint>();
        var wallSequence = new ArrayList<NamespacedId>();
        plan.visit((point,role,block) -> {
            assertEquals(shelter().positionAt(points.size()),point);
            var indexed = plan.cellAt(points.size());
            assertEquals(new MaterializedShelter.Cell(point, role, block), indexed);
            points.add(point);
            if (role == ShelterPlan.Role.ENTRANCE || role == ShelterPlan.Role.CLEARANCE) {
                assertTrue(block.isNone());
            } else {
                var value = block.toOptional().orElseThrow();
                counts.computeIfAbsent(role, ignored -> new HashMap<>()).merge(value,1,Integer::sum);
                if (role == ShelterPlan.Role.WALL) wallSequence.add(value);
            }
        });
        assertEquals(125,points.size());
        assertEquals(points.size(), plan.cellCount());
        assertEquals(List.of(new PlacementMaterialDemand.ItemCount(ANDESITE,6),
                new PlacementMaterialDemand.ItemCount(DIORITE,5),
                new PlacementMaterialDemand.ItemCount(WOOD,50),
                new PlacementMaterialDemand.ItemCount(STONE,35)), plan.blockCounts());
        assertEquals(Map.of(WOOD,25),counts.get(ShelterPlan.Role.FLOOR));
        assertEquals(Map.of(WOOD,25),counts.get(ShelterPlan.Role.ROOF));
        assertEquals(Map.of(STONE,35,ANDESITE,6,DIORITE,5),counts.get(ShelterPlan.Role.WALL));
        for (int i = 0; i < wallSequence.size(); i++) {
            int before = i * 11 / 46;
            int after = (i+1) * 11 / 46;
            assertEquals(before == after ? STONE : before < 6 ? ANDESITE : DIORITE,wallSequence.get(i));
        }
        assertEquals(List.of(new ConstructionPalette.Allocation(STONE,35),
                new ConstructionPalette.Allocation(ANDESITE,6),new ConstructionPalette.Allocation(DIORITE,5)),
                plan.palettes().get(ShelterPlan.Role.WALL));
        assertEquals(50,stock.getLast().available());
        assertThrows(UnsupportedOperationException.class, () -> plan.palettes().clear());
        assertThrows(NullPointerException.class, () -> plan.visit(null));
        var repeated = new ArrayList<NamespacedId>();
        plan.visit((point,role,block) -> { if(role==ShelterPlan.Role.WALL) repeated.add(block.toOptional().orElseThrow()); });
        assertEquals(wallSequence,repeated);
    }

    @Test
    void shortageIsAtomicAcrossRolesAndCannotSubstituteFamily() {
        var stock = List.of(rock(STONE,95),wood(500));
        assertEquals(new MaterializedShelter.Failure(ShelterPlan.Role.ROOF,ConstructionPalette.Failure.INSUFFICIENT_STOCK),
                MaterializedShelter.create(shelter(),ROCK,ROCK,ROCK,stock).err().toOptional().orElseThrow());
        assertEquals(95,stock.getFirst().available());
        assertEquals(new MaterializedShelter.Failure(ShelterPlan.Role.FLOOR,ConstructionPalette.Failure.DUPLICATE_BLOCK),
                MaterializedShelter.create(shelter(),ROCK,ROCK,ROCK,List.of(rock(STONE,96),rock(STONE,96))).err().toOptional().orElseThrow());
        var exact = MaterializedShelter.create(shelter(),ROCK,ROCK,ROCK,List.of(rock(STONE,96))).ok().toOptional().orElseThrow();
        assertEquals(96,exact.palettes().values().stream().flatMap(List::stream).mapToInt(ConstructionPalette.Allocation::count).sum());
    }

    @Test
    void mandatoryRoleTagsAndBoundsAndNullContracts() {
        var wallOnly = new ConstructionPalette.Candidate(STONE,MINERAL,Set.of(RAW,WALL),999,true);
        assertEquals(ShelterPlan.Role.FLOOR,MaterializedShelter.create(shelter(),ROCK,ROCK,ROCK,
                List.of(wallOnly)).err().toOptional().orElseThrow().role());
        var stock = java.util.Collections.nCopies(ConstructionPalette.MAX_CANDIDATES+1,wood(999));
        assertEquals(ConstructionPalette.Failure.CAPACITY,
                MaterializedShelter.create(shelter(),PLANKS,PLANKS,PLANKS,stock).err().toOptional().orElseThrow().cause());
        assertThrows(NullPointerException.class, () -> MaterializedShelter.create(null,ROCK,ROCK,ROCK,List.of()));
        assertThrows(NullPointerException.class, () -> MaterializedShelter.create(shelter(),null,ROCK,ROCK,List.of()));
        assertThrows(NullPointerException.class, () -> MaterializedShelter.create(shelter(),ROCK,ROCK,ROCK,null));
        assertThrows(NullPointerException.class, () -> new MaterializedShelter.Preference(null,Set.of()));
        assertThrows(NullPointerException.class, () -> new MaterializedShelter.Preference(MINERAL,null));
        assertEquals(MINERAL,ROCK.family());
        assertEquals(Set.of(RAW),ROCK.processing());
    }
}
