package com.asdrucorp.intellip.project;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PackMcmetaTest {

    private static final PackFormats MODERN = new PackFormats(new PackVersion(120, 0), new PackVersion(97, 1));
    private static final PackFormats LEGACY = new PackFormats(PackVersion.of(48), PackVersion.of(34));

    @Test
    void modernDataPackUsesMinAndMaxFormat() {
        String text = PackMcmeta.dataPack(MODERN, "Graph thing");
        assertThat(text).isEqualTo("""
                {
                  "pack": {
                    "min_format": [120, 0],
                    "max_format": [120, 0],
                    "description": ["Graph thing"]
                  }
                }
                """);
    }

    @Test
    void modernResourcePackUsesTheResourceFormat() {
        JsonObject pack = parse(PackMcmeta.resourcePack(MODERN, "Graph thing"));
        assertThat(pack.getAsJsonArray("min_format").toString()).isEqualTo("[97,1]");
        assertThat(pack.getAsJsonArray("max_format").toString()).isEqualTo("[97,1]");
        assertThat(pack.has("pack_format")).isFalse();
    }

    @Test
    void olderVersionsUsePackFormat() {
        JsonObject data = parse(PackMcmeta.dataPack(LEGACY, "Old"));
        assertThat(data.get("pack_format").getAsInt()).isEqualTo(48);
        assertThat(data.has("min_format")).isFalse();
        assertThat(parse(PackMcmeta.resourcePack(LEGACY, "Old")).get("pack_format").getAsInt()).isEqualTo(34);
    }

    @Test
    void thresholdIsTheFirstFormatThatUnderstandsMinMax() {
        assertThat(parse(PackMcmeta.dataPack(new PackFormats(PackVersion.of(81), PackVersion.of(64)), "x"))
                .has("pack_format")).isTrue();
        assertThat(parse(PackMcmeta.dataPack(new PackFormats(PackVersion.of(82), PackVersion.of(65)), "x"))
                .has("min_format")).isTrue();
        assertThat(parse(PackMcmeta.resourcePack(new PackFormats(PackVersion.of(82), PackVersion.of(65)), "x"))
                .has("min_format")).isTrue();
    }

    @Test
    void descriptionIsEscaped() {
        String tricky = """
                Say "hi" \\ bye""";
        JsonObject pack = parse(PackMcmeta.dataPack(MODERN, tricky));
        assertThat(pack.getAsJsonArray("description").get(0).getAsString()).isEqualTo(tricky);
    }

    private static JsonObject parse(String mcmeta) {
        return JsonParser.parseString(mcmeta).getAsJsonObject().getAsJsonObject("pack");
    }
}
