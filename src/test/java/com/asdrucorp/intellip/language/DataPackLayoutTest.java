package com.asdrucorp.intellip.language;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DataPackLayoutTest {

    /** A slice of a real {@code reports/datapack.json} (26.3), plus a registry from a future version. */
    private static final JsonObject REPORT = JsonParser.parseString("""
            {
              "others": {
                "function": {"elements": true, "format": "mcfunction", "stable": true, "tags": true},
                "structure": {"elements": true, "format": "structure", "stable": true, "tags": false}
              },
              "registries": {
                "minecraft:advancement": {"elements": true, "stable": true, "tags": true},
                "minecraft:block": {"elements": false, "stable": true, "tags": true},
                "minecraft:worldgen/biome": {"elements": true, "stable": true, "tags": true},
                "minecraft:brand_new_thing": {"elements": true, "stable": false, "tags": false}
              }
            }
            """).getAsJsonObject();

    @Test
    void reportGivesFoldersExtensionsAndTagFolders() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("function"))
                .isEqualTo(new DataPackLayout.Kind("function", "function", ".mcfunction", "tags/function"));
        assertThat(layout.kind("structure"))
                .isEqualTo(new DataPackLayout.Kind("structure", "structure", ".nbt", null));
        assertThat(layout.kind("minecraft:advancement").folder()).isEqualTo("advancement");
        assertThat(layout.kind("advancement").folder()).isEqualTo("advancement");
        assertThat(layout.kind("minecraft:worldgen/biome").tagFolder()).isEqualTo("tags/worldgen/biome");
    }

    @Test
    void reportSaysWhichKindsHaveElementsAndTags() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("minecraft:block").folder()).isNull();
        assertThat(layout.kind("minecraft:block").tagFolder()).isEqualTo("tags/block");
        assertThat(layout.kind("minecraft:brand_new_thing").folder()).isEqualTo("brand_new_thing");
        assertThat(layout.kind("minecraft:brand_new_thing").tagFolder()).isNull();
    }

    @Test
    void unknownKindsFollowTheRegistryConvention() {
        DataPackLayout layout = DataPackLayout.fromReport(REPORT);

        assertThat(layout.kind("minecraft:not_in_report"))
                .isEqualTo(new DataPackLayout.Kind("minecraft:not_in_report", "not_in_report", ".json", "tags/not_in_report"));
        assertThat(layout.kind("modded:gizmo").folder()).isEqualTo("modded/gizmo");
    }

    @Test
    void legacyLayoutUsesPluralFoldersBeforeFormat45() {
        DataPackLayout plural = DataPackLayout.legacy(false);

        assertThat(plural.kind("function").folder()).isEqualTo("functions");
        assertThat(plural.kind("function").tagFolder()).isEqualTo("tags/functions");
        assertThat(plural.kind("minecraft:loot_table").folder()).isEqualTo("loot_tables");
        assertThat(plural.kind("minecraft:item_modifier").folder()).isEqualTo("item_modifiers");
        assertThat(plural.kind("structure").folder()).isEqualTo("structures");
        assertThat(plural.kind("minecraft:block").tagFolder()).isEqualTo("tags/blocks");
        // Folders that were never plural stay singular.
        assertThat(plural.kind("minecraft:damage_type").folder()).isEqualTo("damage_type");
        assertThat(plural.kind("minecraft:worldgen/biome").tagFolder()).isEqualTo("tags/worldgen/biome");
    }

    @Test
    void legacyLayoutFromFormat45IsSingular() {
        DataPackLayout singular = DataPackLayout.legacy(true);

        assertThat(singular.kind("function").folder()).isEqualTo("function");
        assertThat(singular.kind("minecraft:recipe").folder()).isEqualTo("recipe");
        assertThat(singular.kind("minecraft:item").tagFolder()).isEqualTo("tags/item");
    }
}
