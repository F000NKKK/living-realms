package io.github.f000nkkk.livingrealms.platform.resources;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ConstructionScaffoldResourcesTest {
    private static final String ASSETS = "assets/livingrealms/";
    private static final String DATA = "data/livingrealms/";
    private static final String PATH = "construction_scaffold.json";

    private static String resource(String path) throws IOException {
        try (var stream = ConstructionScaffoldResourcesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void blockHasModelAndEmptyLootButNoPlayerItemOrRecipe() throws IOException {
        assertTrue(resource(ASSETS + "blockstates/" + PATH).contains("livingrealms:block/construction_scaffold"));
        assertTrue(resource(ASSETS + "models/block/" + PATH).contains("minecraft:block/cube_all"));
        assertEquals("{\"type\":\"minecraft:block\",\"pools\":[]}",
                resource(DATA + "loot_table/blocks/" + PATH).replaceAll("\\s+", ""));
        var loader = ConstructionScaffoldResourcesTest.class.getClassLoader();
        assertNull(loader.getResource(ASSETS + "items/" + PATH));
        assertNull(loader.getResource(ASSETS + "models/item/" + PATH));
        assertNull(loader.getResource(DATA + "recipe/" + PATH));
        assertTrue(resource(ASSETS + "lang/en_us.json").contains("\"block.livingrealms.construction_scaffold\""));
        assertTrue(resource(ASSETS + "lang/ru_ru.json").contains("\"block.livingrealms.construction_scaffold\""));
    }
}
