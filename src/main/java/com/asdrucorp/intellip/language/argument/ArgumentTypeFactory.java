package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.TokenKind;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import java.util.List;
import java.util.Map;

/**
 * Maps a {@code commands.json} parser id plus its {@code properties} to a Brigadier {@link ArgumentType}.
 * Unknown parsers become a {@link GreedyTokenArgument}; they never fail.
 *
 * <p>Arguments that refer to data pack resources get the resource kind to suggest from (see
 * {@link DataPackLayout}). Most say it themselves: resource parsers carry a {@code registry} property, and
 * {@code function}, {@code loot_table}, {@code loot_predicate}, {@code loot_modifier} and {@code dialog} name it in the
 * parser id. Before 1.20.5 the game used a plain {@code resource_location} with a server-side suggestion provider
 * that the report does not record; for those, the argument's name in the tree decides ({@link #LEGACY_NAMED_KINDS}).
 */
public final class ArgumentTypeFactory {

    private static final List<String> COLORS = List.of(
            "aqua", "black", "blue", "dark_aqua", "dark_blue", "dark_gray", "dark_green", "dark_purple",
            "dark_red", "gold", "gray", "green", "light_purple", "red", "reset", "white", "yellow");
    private static final List<String> SWIZZLE_ALL = List.of(
            "x", "y", "z", "xy", "yx", "xz", "zx", "yz", "zy", "xyz", "xzy", "yxz", "yzx", "zxy", "zyx");
    private static final List<String> DIMENSIONS = List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
    private static final String NUMBER = "-?\\d+(\\.\\d+)?";
    private static final String INT = "-?\\d+";

    /**
     * Resource kinds of {@code minecraft:resource_location} arguments by their name in the command tree, for the
     * versions where advancements, recipes, loot tables, predicates and item modifiers had no dedicated parser or
     * registry property ({@code advancement grant <targets> only <advancement>}, {@code place template <template>}).
     */
    private static final Map<String, String> LEGACY_NAMED_KINDS = Map.of(
            "advancement", "minecraft:advancement",
            "recipe", "minecraft:recipe",
            "loot_table", "minecraft:loot_table",
            "predicate", "minecraft:predicate",
            "modifier", "minecraft:item_modifier",
            "template", DataPackLayout.STRUCTURE,
            "function", DataPackLayout.FUNCTION);

    private final RegistryData registries;

    public ArgumentTypeFactory(RegistryData registries) {
        this.registries = registries;
    }

    public boolean isKnown(ArgumentType<?> type) {
        return !(type instanceof GreedyTokenArgument);
    }

    public ArgumentType<?> create(String parser, JsonObject properties) {
        return create("", parser, properties);
    }

    /**
     * @param name       the argument's name in the command tree, e.g. {@code targets} or {@code advancement}
     * @param parser     the parser id, e.g. {@code minecraft:entity}
     * @param properties the parser's properties, may be null
     */
    public ArgumentType<?> create(String name, String parser, JsonObject properties) {
        JsonObject props = properties == null ? new JsonObject() : properties;
        String registry = stringProp(props, "registry", "");
        return switch (parser) {
            // Brigadier's own types
            case "brigadier:bool" -> BoolArgumentType.bool();
            case "brigadier:integer" -> IntegerArgumentType.integer(
                    intProp(props, "min", Integer.MIN_VALUE), intProp(props, "max", Integer.MAX_VALUE));
            case "brigadier:long" -> LongArgumentType.longArg(
                    props.has("min") ? props.get("min").getAsLong() : Long.MIN_VALUE,
                    props.has("max") ? props.get("max").getAsLong() : Long.MAX_VALUE);
            case "brigadier:float" -> FloatArgumentType.floatArg(
                    props.has("min") ? props.get("min").getAsFloat() : -Float.MAX_VALUE,
                    props.has("max") ? props.get("max").getAsFloat() : Float.MAX_VALUE);
            case "brigadier:double" -> DoubleArgumentType.doubleArg(
                    props.has("min") ? props.get("min").getAsDouble() : -Double.MAX_VALUE,
                    props.has("max") ? props.get("max").getAsDouble() : Double.MAX_VALUE);
            case "brigadier:string" -> switch (stringProp(props, "type", "word")) {
                case "greedy" -> StringArgumentType.greedyString();
                case "phrase" -> StringArgumentType.string();
                default -> StringArgumentType.word();
            };

            // Entities
            case "minecraft:entity", "minecraft:game_profile" ->
                    new EntityArgument(false, registries.entries("minecraft:entity_type"));
            case "minecraft:score_holder" -> new EntityArgument(true, registries.entries("minecraft:entity_type"));

            // Coordinates
            case "minecraft:block_pos" -> new CoordinatesArgument(3, true, true);
            case "minecraft:vec3" -> new CoordinatesArgument(3, true, false);
            case "minecraft:vec2" -> new CoordinatesArgument(2, false, false);
            case "minecraft:column_pos" -> new CoordinatesArgument(2, false, true);
            case "minecraft:rotation" -> new CoordinatesArgument(2, false, false);
            case "minecraft:angle" -> WordArgument.matching(TokenKind.COORDINATE, "an angle", "~?(" + NUMBER + ")?", List.of("~"));

            // Resource locations
            case "minecraft:resource", "minecraft:resource_key" ->
                    ResourceArgument.id(false, registries.entries(registry), registryKind(registry));
            case "minecraft:resource_or_tag", "minecraft:resource_or_tag_key", "minecraft:resource_selector" ->
                    ResourceArgument.id(true, registries.entries(registry), registryKind(registry));
            case "minecraft:resource_location" -> ResourceArgument.id(false, List.of(), LEGACY_NAMED_KINDS.get(name));
            case "minecraft:loot_table" -> ResourceArgument.id(false, List.of(), "minecraft:loot_table");
            case "minecraft:loot_predicate" -> ResourceArgument.id(false, List.of(), "minecraft:predicate");
            case "minecraft:loot_modifier" -> ResourceArgument.id(false, List.of(), "minecraft:item_modifier");
            case "minecraft:dialog" -> ResourceArgument.id(false, List.of(), "minecraft:dialog");
            case "minecraft:function" -> ResourceArgument.id(true, List.of(), DataPackLayout.FUNCTION);
            case "minecraft:dimension" -> ResourceArgument.id(false, DIMENSIONS, "minecraft:dimension");
            case "minecraft:entity_summon" -> ResourceArgument.id(false, registries.entries("minecraft:entity_type"));
            case "minecraft:mob_effect" -> ResourceArgument.id(false, registries.entries("minecraft:mob_effect"));
            case "minecraft:item_stack" ->
                    ResourceArgument.withData(false, false, true, true, registries.entries("minecraft:item"));
            case "minecraft:item_predicate" ->
                    ResourceArgument.withData(true, true, true, true, registries.entries("minecraft:item"), "minecraft:item");
            case "minecraft:block_state" ->
                    ResourceArgument.withData(false, false, true, true, registries.entries("minecraft:block"));
            case "minecraft:block_predicate" ->
                    ResourceArgument.withData(true, false, true, true, registries.entries("minecraft:block"), "minecraft:block");
            case "minecraft:particle" ->
                    ResourceArgument.withData(false, false, false, true, registries.entries("minecraft:particle_type"));

            // SNBT and text
            case "minecraft:nbt_compound_tag", "minecraft:style" -> new SnbtArgument(true, false);
            case "minecraft:nbt_tag", "minecraft:component" -> new SnbtArgument(false, false);
            case "minecraft:nbt_path" -> new SnbtArgument(false, true);
            case "minecraft:message" -> new MessageArgument();

            // Words
            case "minecraft:objective", "minecraft:team" -> WordArgument.any(TokenKind.IDENTIFIER, "a name", List.of());
            case "minecraft:objective_criteria" -> WordArgument.any(TokenKind.IDENTIFIER, "a criterion",
                    List.of("dummy", "trigger", "deathCount", "playerKillCount", "totalKillCount", "health", "xp", "level", "food", "air", "armor"));
            case "minecraft:operation" ->
                    WordArgument.oneOf(TokenKind.OPERATOR, List.of("=", "+=", "-=", "*=", "/=", "%=", "<", ">", "><"));
            case "minecraft:entity_anchor" -> WordArgument.oneOf(TokenKind.LITERAL, List.of("eyes", "feet"));
            case "minecraft:gamemode" ->
                    WordArgument.oneOf(TokenKind.LITERAL, List.of("adventure", "creative", "spectator", "survival"));
            case "minecraft:heightmap" -> WordArgument.oneOf(TokenKind.LITERAL, List.of(
                    "motion_blocking", "motion_blocking_no_leaves", "ocean_floor", "world_surface"));
            case "minecraft:template_mirror" -> WordArgument.oneOf(TokenKind.LITERAL, List.of("none", "front_back", "left_right"));
            case "minecraft:template_rotation" ->
                    WordArgument.oneOf(TokenKind.LITERAL, List.of("none", "clockwise_90", "counterclockwise_90", "180"));
            case "minecraft:color" -> WordArgument.oneOf(TokenKind.LITERAL, COLORS);
            case "minecraft:swizzle" -> WordArgument.oneOf(TokenKind.LITERAL, SWIZZLE_ALL, List.of("x", "y", "z", "xy", "xz", "yz", "xyz"));
            case "minecraft:scoreboard_slot" -> WordArgument.any(TokenKind.LITERAL, "a display slot",
                    List.of("list", "sidebar", "below_name"));
            case "minecraft:item_slot", "minecraft:item_slots" -> WordArgument.any(TokenKind.IDENTIFIER, "a slot",
                    List.of("weapon.mainhand", "weapon.offhand", "armor.head", "armor.chest", "armor.legs", "armor.feet", "container.0", "hotbar.0", "inventory.0"));
            case "minecraft:int_range" -> WordArgument.matching(TokenKind.NUMBER, "an integer range",
                    "(" + INT + ")?(\\.\\.(" + INT + ")?)?", List.of());
            case "minecraft:float_range" -> WordArgument.matching(TokenKind.NUMBER, "a range",
                    "(" + NUMBER + ")?(\\.\\.(" + NUMBER + ")?)?", List.of());
            case "minecraft:time" -> WordArgument.matching(TokenKind.NUMBER, "a time (e.g. 20, 5s, 1d)",
                    "\\d+(\\.\\d+)?[dst]?", List.of());
            case "minecraft:uuid" -> WordArgument.matching(TokenKind.IDENTIFIER, "a UUID",
                    "[0-9a-fA-F]{1,8}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,12}", List.of());
            case "minecraft:hex_color" -> WordArgument.matching(TokenKind.NUMBER, "a hex color", "#?[0-9a-fA-F]{6}", List.of());

            default -> new GreedyTokenArgument(parser);
        };
    }

    private static String registryKind(String registry) {
        return registry.isEmpty() ? null : RegistryData.normalize(registry);
    }

    private static int intProp(JsonObject props, String key, int fallback) {
        return props.has(key) ? props.get(key).getAsInt() : fallback;
    }

    private static String stringProp(JsonObject props, String key, String fallback) {
        return props.has(key) ? props.get(key).getAsString() : fallback;
    }
}
