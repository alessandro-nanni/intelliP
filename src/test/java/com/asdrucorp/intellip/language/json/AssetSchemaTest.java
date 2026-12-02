package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.McFunctionLanguageSupport;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Resource pack files, learned from a stand-in for the client jar's assets and its client codecs. */
class AssetSchemaTest {

    /** Vanilla assets, relative to {@code assets/}, as the client jar has them. */
    private static final Map<String, String> VANILLA = Map.of(
            "minecraft/models/item/generated.json", "{\"textures\": {}}",
            "minecraft/models/item/stick.json", "{\"parent\": \"minecraft:item/generated\", \"textures\": {\"layer0\": \"minecraft:item/stick\"}}",
            "minecraft/models/item/diamond.json", "{\"parent\": \"minecraft:item/generated\", \"textures\": {\"layer0\": \"minecraft:item/diamond\"}}",
            "minecraft/items/stick.json", "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"minecraft:item/stick\"}}",
            "minecraft/items/diamond.json", "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"minecraft:item/diamond\"}}",
            "minecraft/font/default.json", "{\"providers\": [{\"type\": \"bitmap\", \"file\": \"minecraft:font/ascii.png\", \"chars\": [\"a\"]}]}");

    private static final DataPackContents VANILLA_FILES = DataPackContents.of(List.of(
            "minecraft/models/item/generated.json", "minecraft/models/item/stick.json", "minecraft/models/item/diamond.json",
            "minecraft/items/stick.json", "minecraft/items/diamond.json",
            "minecraft/textures/item/stick.png", "minecraft/textures/item/diamond.png", "minecraft/textures/font/ascii.png",
            "minecraft/font/default.json"));

    private static McFunctionLanguageSupport languages() {
        CodecType.Dispatch itemModel = new CodecType.Dispatch("type", new CodecType.Ref("mapper:item_models", false));
        CodecType.Record model = new CodecType.Record("model");
        model.fields().put("model", new CodecType.Ref("assets/models", false));
        CodecType.Record clientItem = new CodecType.Record("client_item");
        clientItem.fields().put("model", itemModel);
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VANILLA.forEach((path, json) -> builder.addAsset(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(model, clientItem), Map.of(),
                Map.of("mapper:item_models", Map.of("minecraft:model", model, "minecraft:empty", new CodecType.Record("empty"))),
                Map.of("items", clientItem));
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES, VANILLA_FILES);
        return new McFunctionLanguageSupport(FallbackGrammar.grammar(), VanillaSample.RESOURCES,
                new JsonResources(VanillaSample.REGISTRIES, schema, VANILLA_FILES));
    }

    private static LanguageSupport file(String path, String... projectAssets) {
        return languages().withResourcePackFiles(List.of(projectAssets)).forFile(path);
    }

    private static List<String> labels(LanguageSupport support, String text) {
        int caret = text.indexOf('|');
        return support.complete(text.replace("|", ""), caret).items().stream().map(CompletionItem::label).toList();
    }

    @Test
    void assetKindsAreTheFolderBelowTheNamespace() {
        assertThat(AssetKinds.ofAssetPath("minecraft/models/block/stone.json")).contains("assets/models");
        assertThat(AssetKinds.ofFile("C:\\p\\resourcepack\\assets\\demo\\items\\wand.json")).contains("assets/items");
        assertThat(AssetKinds.ofFile("/p/data/demo/loot_table/a.json")).isEmpty();
        assertThat(AssetKinds.ofAssetPath("minecraft/gpu_warnlist.json")).isEmpty();
    }

    @Test
    void modelTexturesAndParentsAreLearnedFromTheClientJar() {
        String model = "/p/assets/demo/models/item/wand.json";

        assertThat(labels(file(model), "{\"parent\": \"minecraft:item/|\"}")).contains("minecraft:item/generated");
        assertThat(labels(file(model), "{\"textures\": {\"layer0\": \"minecraft:item/|\"}}"))
                .containsExactly("minecraft:item/diamond", "minecraft:item/stick");
        // the project's own textures too, linked
        LanguageSupport withProject = file(model, "demo/textures/item/wand.png");
        String text = "{\"textures\": {\"layer0\": \"demo:item/wand\"}}";
        assertThat(labels(withProject, "{\"textures\": {\"layer0\": \"demo:|\"}}")).containsExactly("demo:item/wand");
        assertThat(withProject.linkAt(text, text.indexOf("wand"))).map(DocumentLink::path)
                .contains("demo/textures/item/wand.png");
    }

    @Test
    void valuesWrittenWithTheirExtensionLinkToo() {
        String font = "/p/assets/demo/font/icons.json";
        LanguageSupport support = file(font, "demo/textures/font/icons.png");
        String text = "{\"providers\": [{\"type\": \"bitmap\", \"file\": \"demo:font/icons.png\", \"chars\": [\"a\"]}]}";

        assertThat(support.linkAt(text, text.indexOf("icons"))).map(DocumentLink::path)
                .contains("demo/textures/font/icons.png");
        assertThat(labels(support, "{\"providers\": [{\"type\": \"bitmap\", \"file\": \"demo:|\"}]}"))
                .containsExactly("demo:font/icons.png");
    }

    @Test
    void itemDefinitionTypesComeFromTheGamesIdMapper() {
        String item = "/p/assets/demo/items/wand.json";

        assertThat(labels(file(item), "{\"model\": {\"type\": \"|\"}}"))
                .containsExactly("minecraft:empty", "minecraft:model");
        assertThat(file(item).diagnose("{\"model\": {\"type\": \"minecraft:modle\"}}")).extracting(Diagnostic::message)
                .containsExactly("Unknown item_models 'minecraft:modle', did you mean 'minecraft:model'?");
        assertThat(labels(file(item, "demo/models/item/wand.json"),
                "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"demo:|\"}}")).containsExactly("demo:item/wand");
    }

    @Test
    void vanillaAssetsHaveNoWarnings() {
        VANILLA.forEach((path, json) -> assertThat(file("/v/assets/" + path).diagnose(json)).as(path).isEmpty());
    }
}
