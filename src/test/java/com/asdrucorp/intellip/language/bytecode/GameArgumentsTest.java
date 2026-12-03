package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameArgumentsTest {

    private final Map<String, GameArgumentInfo> arguments = GameArguments.read(GameFixtures.classes());

    @Test
    void everyRegisteredParserIsFoundUnderItsId() {
        assertThat(arguments).containsOnlyKeys("brigadier:bool", "minecraft:swing_animation", "minecraft:slot_source",
                "minecraft:item_slot", "minecraft:heightmap", "minecraft:context_int_provider");
        assertThat(arguments.get("brigadier:bool").values()).isEmpty();
        assertThat(arguments.get("brigadier:bool").registry()).isNull();
    }

    @Test
    void enumValuesAreTheirSerializedNames() {
        assertThat(arguments.get("minecraft:swing_animation").values()).containsExactly("none", "whack", "stab");
    }

    @Test
    void registriesComeFromTheKeysAConstructorPasses() {
        assertThat(arguments.get("minecraft:slot_source").registry()).isEqualTo("minecraft:slot_source");
        assertThat(arguments.get("minecraft:swing_animation").registry()).isNull();
    }

    @Test
    void slotNamesAreExpandedFromTheirRanges() {
        assertThat(arguments.get("minecraft:slot_source").values()).containsExactly("contents",
                "hotbar.0", "hotbar.1", "hotbar.2", "hotbar.3", "hotbar.4", "hotbar.5", "hotbar.6", "hotbar.7",
                "hotbar.8", "hotbar.*", "weapon.mainhand");
        // singleSlotNames(): no ranges
        assertThat(arguments.get("minecraft:item_slot").values()).contains("hotbar.8", "weapon.mainhand")
                .doesNotContain("hotbar.*");
    }

    /** 26.4: {@code SerializableArgumentTypes} registers each parser by its class's {@code TYPE}. */
    @Test
    void parsersRegisteredByTheirTypeAreFound() {
        assertThat(arguments.get("minecraft:heightmap").values()).containsExactly("world_surface", "ocean_floor");
        assertThat(arguments.get("minecraft:heightmap").registry()).isNull();
    }

    /** 26.4: the registry key is passed by the constructor of an object the argument creates. */
    @Test
    void registriesAreFoundInTheConstructorsOfCreatedObjects() {
        assertThat(arguments.get("minecraft:context_int_provider").registry())
                .isEqualTo("minecraft:context_int_provider");
    }

    @Test
    void anEmptyJarDescribesNothing() {
        assertThat(GameArguments.read(new ClassIndex(Map.of()))).isEmpty();
    }
}
