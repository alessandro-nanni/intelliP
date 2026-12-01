package com.asdrucorp.intellip.ui.explorer;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a folder of a pack holds, read from its name and where it sits: {@code data/<ns>/loot_table} is the loot tables,
 * {@code assets/<ns>/textures/block} is still textures. Pure logic, so it needs no Swing.
 */
enum FolderKind {
    DATA, ASSETS, NAMESPACE,
    FUNCTION, ADVANCEMENT, RECIPE, LOOT_TABLE, PREDICATE, ITEM_MODIFIER, STRUCTURE, TAGS, DIMENSION, WORLDGEN,
    ENCHANTMENT, DAMAGE_TYPE, CHAT_TYPE, JUKEBOX_SONG, TRIM, BANNER_PATTERN, PAINTING,
    TEXTURES, MODELS, BLOCKSTATES, ITEMS, SOUNDS, LANG, FONT, SHADERS, PARTICLES, ATLASES, EQUIPMENT;

    private static final Map<String, FolderKind> BY_NAME = Map.ofEntries(
            Map.entry("function", FUNCTION), Map.entry("functions", FUNCTION),
            Map.entry("advancement", ADVANCEMENT), Map.entry("advancements", ADVANCEMENT),
            Map.entry("recipe", RECIPE), Map.entry("recipes", RECIPE),
            Map.entry("loot_table", LOOT_TABLE), Map.entry("loot_tables", LOOT_TABLE),
            Map.entry("predicate", PREDICATE), Map.entry("predicates", PREDICATE),
            Map.entry("item_modifier", ITEM_MODIFIER), Map.entry("item_modifiers", ITEM_MODIFIER),
            Map.entry("structure", STRUCTURE), Map.entry("structures", STRUCTURE),
            Map.entry("tags", TAGS),
            Map.entry("dimension", DIMENSION), Map.entry("dimension_type", DIMENSION),
            Map.entry("worldgen", WORLDGEN),
            Map.entry("enchantment", ENCHANTMENT), Map.entry("enchantment_provider", ENCHANTMENT),
            Map.entry("damage_type", DAMAGE_TYPE),
            Map.entry("chat_type", CHAT_TYPE),
            Map.entry("jukebox_song", JUKEBOX_SONG),
            Map.entry("trim_pattern", TRIM), Map.entry("trim_material", TRIM),
            Map.entry("banner_pattern", BANNER_PATTERN),
            Map.entry("painting_variant", PAINTING),
            Map.entry("textures", TEXTURES),
            Map.entry("models", MODELS),
            Map.entry("blockstates", BLOCKSTATES),
            Map.entry("items", ITEMS),
            Map.entry("sounds", SOUNDS),
            Map.entry("lang", LANG),
            Map.entry("font", FONT),
            Map.entry("shaders", SHADERS), Map.entry("post_effect", SHADERS),
            Map.entry("particles", PARTICLES),
            Map.entry("atlases", ATLASES),
            Map.entry("equipment", EQUIPMENT));

    /**
     * The kind of folder {@code name}, or {@code null} for a plain one.
     *
     * @param ancestors the names of the folders above it, outermost first
     */
    static FolderKind of(String name, List<String> ancestors) {
        int root = -1;
        for (int i = 0; i < ancestors.size() && root < 0; i++) {
            if (isRoot(ancestors.get(i))) {
                root = i;
            }
        }
        if (root < 0) {
            return isRoot(name) ? rootKind(name) : null;
        }
        // ancestors[root + 1] (or the folder itself) is the namespace; the outermost kind below it wins.
        for (int i = root + 2; i < ancestors.size(); i++) {
            FolderKind kind = BY_NAME.get(lower(ancestors.get(i)));
            if (kind != null) {
                return kind;
            }
        }
        return root + 1 < ancestors.size() ? BY_NAME.get(lower(name)) : NAMESPACE;
    }

    private static boolean isRoot(String name) {
        String lower = lower(name);
        return lower.equals("data") || lower.equals("assets");
    }

    private static FolderKind rootKind(String name) {
        return lower(name).equals("data") ? DATA : ASSETS;
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
