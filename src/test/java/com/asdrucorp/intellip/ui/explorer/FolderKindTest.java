package com.asdrucorp.intellip.ui.explorer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FolderKindTest {

    @Test
    void packRootsAreRecognizedAnywhere() {
        assertThat(FolderKind.of("data", List.of())).isEqualTo(FolderKind.DATA);
        assertThat(FolderKind.of("assets", List.of("resourcepack"))).isEqualTo(FolderKind.ASSETS);
    }

    @Test
    void registryFoldersBelowANamespace() {
        assertThat(FolderKind.of("loot_table", List.of("data", "mypack"))).isEqualTo(FolderKind.LOOT_TABLE);
        assertThat(FolderKind.of("loot_tables", List.of("datapack", "data", "mypack"))).isEqualTo(FolderKind.LOOT_TABLE);
        assertThat(FolderKind.of("textures", List.of("assets", "mypack"))).isEqualTo(FolderKind.TEXTURES);
    }

    @Test
    void folderBelowDataOrAssetsIsANamespaceEvenWhenNamedLikeAKind() {
        assertThat(FolderKind.of("function", List.of("data"))).isEqualTo(FolderKind.NAMESPACE);
        assertThat(FolderKind.of("mypack", List.of("datapack", "data"))).isEqualTo(FolderKind.NAMESPACE);
        assertThat(FolderKind.of("minecraft", List.of("assets"))).isEqualTo(FolderKind.NAMESPACE);
    }

    @Test
    void foldersOutsideAPackAreAlwaysPlain() {
        assertThat(FolderKind.of("function", List.of())).isNull();
        assertThat(FolderKind.of("recipe", List.of("src"))).isNull();
    }

    @Test
    void subFoldersKeepTheOutermostKind() {
        assertThat(FolderKind.of("chests", List.of("data", "ns", "loot_table"))).isEqualTo(FolderKind.LOOT_TABLE);
        assertThat(FolderKind.of("structure", List.of("data", "ns", "worldgen"))).isEqualTo(FolderKind.WORLDGEN);
        assertThat(FolderKind.of("item", List.of("data", "minecraft", "tags"))).isEqualTo(FolderKind.TAGS);
    }

    @Test
    void unknownFoldersRightBelowANamespaceAreMisspelled() {
        assertThat(FolderKind.isMisspelled("lot_tables", List.of("data", "ns"))).isTrue();
        assertThat(FolderKind.isMisspelled("advencementS", List.of("datapack", "data", "ns"))).isTrue();
        assertThat(FolderKind.isMisspelled("Function", List.of("data", "ns"))).isTrue();
        assertThat(FolderKind.isMisspelled("texure", List.of("assets", "ns"))).isTrue();
    }

    @Test
    void realFoldersAndOtherLevelsAreNotMisspelled() {
        assertThat(FolderKind.isMisspelled("loot_table", List.of("data", "ns"))).isFalse();
        assertThat(FolderKind.isMisspelled("advancements", List.of("data", "ns"))).isFalse();
        assertThat(FolderKind.isMisspelled("dialog", List.of("data", "ns"))).isFalse();
        assertThat(FolderKind.isMisspelled("anything", List.of("data", "ns", "function"))).isFalse();
        assertThat(FolderKind.isMisspelled("mypack", List.of("data"))).isFalse();
        assertThat(FolderKind.isMisspelled("src", List.of())).isFalse();
    }

    @Test
    void namesIgnoreCase() {
        assertThat(FolderKind.of("Function", List.of("Data", "ns"))).isEqualTo(FolderKind.FUNCTION);
    }
}
