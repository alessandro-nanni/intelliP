package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameCodecsTest {

    private final GameCodecs.Result codecs = GameCodecs.read(GameFixtures.classes());

    private CodecType.Record record(String className) {
        return codecs.records().stream().filter(r -> r.name().startsWith(className + ".")).findFirst().orElseThrow();
    }

    @Test
    void recordFieldsAndWhatTheyReadAreFound() {
        Map<String, CodecType> rewards = record("net/minecraft/advancements/AdvancementRewards").fields();

        assertThat(rewards).containsOnlyKeys("experience", "loot", "recipes", "function");
        assertThat(rewards.get("experience")).isEqualTo(CodecType.Plain.number(NumberRange.INTEGER));
        assertThat(rewards.get("loot")).isEqualTo(new CodecType.ListOf(new CodecType.Ref("minecraft:loot_table", false)));
        assertThat(rewards.get("recipes")).isEqualTo(new CodecType.ListOf(new CodecType.Ref("minecraft:recipe", false)));
        assertThat(rewards.get("function")).isEqualTo(new CodecType.Ref("function", false));
    }

    @Test
    void rangesComeFromValidatingCodecs() {
        Map<String, CodecType> cooldown = record("net/minecraft/world/item/component/UseCooldown").fields();

        // ExtraCodecs.POSITIVE_FLOAT: compareTo(0) > 0, the upper bound is Float.MAX_VALUE (no bound)
        assertThat(cooldown.get("seconds")).isEqualTo(CodecType.Plain.number(new NumberRange(false, 0.0, true, null, false)));
        assertThat(cooldown.get("uses")).isEqualTo(CodecType.Plain.number(new NumberRange(true, 0.0, false, null, false)));
        // Codec.floatRange(0, 1): a DataFixerUpper method, known by name
        assertThat(cooldown.get("chance")).isEqualTo(CodecType.Plain.number(new NumberRange(false, 0.0, false, 1.0, false)));
    }

    @Test
    void positionsAreListsOfWholeNumbers() {
        // Vec3i.CODEC = Codec.INT_STREAM.comapFlatMap(…): [x, y, z]
        assertThat(GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/core/Vec3i", "CODEC"))
                .isEqualTo(new CodecType.ListOf(CodecType.Plain.number(NumberRange.INTEGER)));
    }

    @Test
    void limitedStringsAreStrings() {
        assertThat(GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/item/component/WritableBookContent",
                "PAGE_CODEC")).isEqualTo(new CodecType.Plain(Shape.STRING, false));
    }

    @Test
    void aRecursiveCodecIsTheRecordItBuildsPointingAtItself() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/effect/MobEffectInstance",
                "MAP_CODEC");

        assertThat(type).isInstanceOf(CodecType.Record.class);
        CodecType.Record effect = (CodecType.Record) type;
        assertThat(effect.fields()).containsOnlyKeys("amplifier", "hidden_effect");
        assertThat(effect.fields().get("hidden_effect")).isSameAs(effect);
    }

    @Test
    void checksWrittenAsIfStatementsGiveTheirBounds() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/util/ExtraCodecs", "AT_MOST_TEN");

        assertThat(type).isEqualTo(CodecType.Plain.number(new NumberRange(true, null, false, 10.0, false)));
    }

    @Test
    void nestedCodecsAndMapsAreFollowed() {
        Map<String, CodecType> advancement = record("net/minecraft/advancements/Advancement").fields();

        assertThat(advancement.get("rewards")).isSameAs(record("net/minecraft/advancements/AdvancementRewards"));
        assertThat(advancement.get("criteria")).isEqualTo(new CodecType.MapOf(new CodecType.Plain(Shape.STRING, false)));
        assertThat(advancement.get("sends_telemetry_event")).isEqualTo(new CodecType.Plain(Shape.BOOLEAN, false));
    }

    @Test
    void rootCodecsComeFromRegistryCodecPairs() {
        assertThat(codecs.roots()).containsOnlyKeys("minecraft:advancement");
        assertThat(codecs.roots().get("minecraft:advancement")).isSameAs(record("net/minecraft/advancements/Advancement"));
    }

    @Test
    void registeredTypesOfADispatchingCodecAreItsVariants() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:float_provider_type");

        assertThat(types).containsOnlyKeys("minecraft:constant", "minecraft:add");
        assertThat(((CodecType.Record) types.get("minecraft:constant")).fields())
                .containsOnlyKeys("value");
        // through a register(registry, name, codec) helper; the inputs are providers again
        assertThat(((CodecType.Record) types.get("minecraft:add")).fields().get("inputs")).isEqualTo(new CodecType.ListOf(
                new CodecType.Dispatch("type", new CodecType.Ref("minecraft:float_provider_type", false))));
    }

    /** 26.3 rule tests and structure processors: {@code Registry.register(RULE_TEST, name, () -> codec)} in a helper. */
    @Test
    void typesThatAreLambdasHandingBackTheirCodecGiveVariants() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:rule_test");

        assertThat(types).containsOnlyKeys("minecraft:tag_match");
        assertThat(((CodecType.Record) types.get("minecraft:tag_match")).fields()).containsOnlyKeys("tag");
    }

    /** 26.4: bootstrap methods take a {@code WritableRegistry}. */
    @Test
    void bootstrapsTakingAWritableRegistryGiveVariantsToo() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:int_provider_type");

        assertThat(types).containsOnlyKeys("minecraft:constant");
        assertThat(((CodecType.Record) types.get("minecraft:constant")).fields()).containsOnlyKeys("value");
    }

    @Test
    void typesKeptInAnIdMapperAreAVariantTableOfTheirOwn() {
        Map<String, CodecType> types = codecs.variants().get("mapper:item_models");

        assertThat(types).containsOnlyKeys("minecraft:model", "minecraft:empty");
        assertThat(((CodecType.Record) types.get("minecraft:model")).fields()).containsOnlyKeys("model");
        // a type whose codec says nothing is still a type
        assertThat(((CodecType.Record) types.get("minecraft:empty")).fields()).isEmpty();
        assertThat(record("net/minecraft/client/renderer/item/ClientItem").fields().get("model"))
                .isEqualTo(new CodecType.Dispatch("type", new CodecType.Ref("mapper:item_models", false)));
    }

    @Test
    void theCodecAFolderIsReadWithIsItsRoot() {
        assertThat(codecs.folders()).containsOnlyKeys("items");
        assertThat(codecs.folders().get("items")).isSameAs(record("net/minecraft/client/renderer/item/ClientItem"));
    }

    @Test
    void anEmptyJarHasNoCodecs() {
        assertThat(GameCodecs.read(new ClassIndex(Map.of()))).isEqualTo(GameCodecs.Result.EMPTY);
    }
}
