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
            "minecraft/font/default.json", "{\"providers\": [{\"type\": \"bitmap\", \"file\": \"minecraft:font/ascii.png\", \"chars\": [\"a\"]}]}",
            // a template names variables its children define; a child names those of its own
            "minecraft/models/block/cube.json", "{\"textures\": {\"particle\": \"#north\"}, \"elements\": [{\"faces\": {\"down\": {\"texture\": \"#down\"}, \"north\": {\"texture\": \"#north\"}}}]}",
            "minecraft/models/block/cube_all.json", "{\"parent\": \"block/cube\", \"textures\": {\"down\": \"#all\", \"north\": \"#all\"}}");

    private static final DataPackContents VANILLA_FILES = DataPackContents.of(List.of(
            "minecraft/models/item/generated.json", "minecraft/models/item/stick.json", "minecraft/models/item/diamond.json",
            "minecraft/items/stick.json", "minecraft/items/diamond.json",
            "minecraft/textures/item/stick.png", "minecraft/textures/item/diamond.png", "minecraft/textures/font/ascii.png",
            "minecraft/font/default.json"));

    private static McFunctionLanguageSupport languages() {
        return languages("mapper:item_models");
    }

    /** @param itemModelTypes where the game keeps item model types: an id mapper, or a client registry since 26.4 */
    private static McFunctionLanguageSupport languages(String itemModelTypes) {
        CodecType.Dispatch itemModel = new CodecType.Dispatch("type", new CodecType.Ref(itemModelTypes, false));
        CodecType.Record model = new CodecType.Record("model");
        model.fields().put("model", new CodecType.Ref("assets/models", false));
        CodecType.Record clientItem = new CodecType.Record("client_item");
        clientItem.fields().put("model", itemModel);
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VANILLA.forEach((path, json) -> builder.addAsset(path, JsonParser.parseString(json)));
        builder.addCodecs(List.of(model, clientItem), Map.of(),
                Map.of(itemModelTypes, Map.of("minecraft:model", model, "minecraft:empty", new CodecType.Record("empty"))),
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
    void itemModelTypesInAClientRegistryComplete() {
        LanguageSupport item = languages("minecraft:item_model_type").forFile("/p/assets/demo/items/wand.json");

        assertThat(labels(item, "{\"model\": {\"type\": \"|\"}}")).containsExactly("minecraft:empty", "minecraft:model");
    }

    @Test
    void textureVariablesComeFromTheModelAndItsParents() {
        String model = "/p/assets/demo/models/block/lamp.json";

        // a face: the model's own variables and those of every vanilla parent
        assertThat(labels(file(model), "{\"parent\": \"minecraft:block/cube_all\", \"textures\": {\"glow\": \"demo:block/glow\"},"
                + " \"elements\": [{\"faces\": {\"up\": {\"texture\": \"|\"}}}]}"))
                .contains("#glow", "#all", "#down", "#north", "#particle");
        // a value of textures: not the key itself, nor the string being written
        assertThat(labels(file(model), "{\"parent\": \"block/cube\", \"textures\": {\"down\": \"#|\", \"side\": \"x\"}}"))
                .contains("#north", "#particle", "#side").doesNotContain("#down");
        // elsewhere, and in other kinds of file, none
        assertThat(labels(file(model), "{\"parent\": \"block/cube\", \"textures\": {\"side\": \"x\"}, \"gui_light\": \"|\"}"))
                .noneMatch(label -> label.startsWith("#"));
        assertThat(labels(file("/p/assets/demo/items/lamp.json"), "{\"model\": {\"model\": \"|\"}}"))
                .noneMatch(label -> label.startsWith("#"));
    }

    @Test
    void textureVariablesAreCached() throws Exception {
        TextureVariables.Model variables = TextureVariables.of(JsonParser.parseString(VANILLA.get("minecraft/models/block/cube_all.json")));
        assertThat(variables.parent()).isEqualTo("minecraft:block/cube");
        assertThat(variables.variables()).containsExactly("down", "all", "north");

        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        VANILLA.forEach((path, json) -> builder.addAsset(path, JsonParser.parseString(json)));
        java.io.StringWriter out = new java.io.StringWriter();
        JsonSchemaCodec.write(builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES, VANILLA_FILES), out);
        JsonSchema read = JsonSchemaCodec.read(new java.io.StringReader(out.toString())).orElseThrow();
        assertThat(read.textureVariables().inherited("block/cube_all"))
                .containsExactly("down", "all", "north", "particle");
    }

    @Test
    void blockstateVariantKeysAreStateStringsOfTheFilesBlock() {
        com.asdrucorp.intellip.language.BlockStates blocks = new com.asdrucorp.intellip.language.BlockStates(Map.of(
                "demo:lamp", Map.of("lit", List.of("true", "false"), "facing", List.of("north", "south"),
                        "waterlogged", List.of("true", "false")),
                "demo:big", Map.of("a", java.util.stream.IntStream.range(0, 16).mapToObj(String::valueOf).toList(),
                        "b", java.util.stream.IntStream.range(0, 16).mapToObj(String::valueOf).toList(),
                        "c", java.util.stream.IntStream.range(0, 16).mapToObj(String::valueOf).toList())));
        JsonSchemaBuilder builder = new JsonSchemaBuilder(FallbackGrammar.layout());
        JsonSchema schema = builder.build(VanillaSample.REGISTRIES, VanillaSample.RESOURCES, VANILLA_FILES);
        McFunctionLanguageSupport languages = new McFunctionLanguageSupport(FallbackGrammar.grammar(), VanillaSample.RESOURCES,
                new JsonResources(VanillaSample.REGISTRIES, schema, VANILLA_FILES, blocks));
        LanguageSupport lamp = languages.forFile("/p/assets/demo/blockstates/lamp.json");

        // nothing written yet: every property, in name order
        assertThat(labels(lamp, "{\"variants\": {\"|\"}}")).hasSize(8)
                .contains("facing=north,lit=true,waterlogged=false");
        // the properties the other keys use, but for those written
        assertThat(labels(lamp, "{\"variants\": {\"facing=north,lit=true\": {}, \"|\"}}"))
                .containsExactlyInAnyOrder("facing=north,lit=false", "facing=south,lit=true", "facing=south,lit=false");
        assertThat(labels(lamp, "{\"variants\": {\"facing=north,lit=true\": {}, \"facing=s|\"}}"))
                .containsExactlyInAnyOrder("facing=south,lit=true", "facing=south,lit=false");
        // too many strings: one property at a time
        assertThat(labels(languages.forFile("/p/assets/demo/blockstates/big.json"), "{\"variants\": {\"a=1,|\"}}"))
                .contains("a=1,b=0", "a=1,c=15").noneMatch(label -> label.startsWith("a=1,a="));
        // another block's file, or another key
        assertThat(labels(languages.forFile("/p/assets/demo/blockstates/stone.json"), "{\"variants\": {\"|\"}}"))
                .noneMatch(label -> label.contains("="));
    }

    @Test
    void vanillaAssetsHaveNoWarnings() {
        VANILLA.forEach((path, json) -> assertThat(file("/v/assets/" + path).diagnose(json)).as(path).isEmpty());
    }
}
