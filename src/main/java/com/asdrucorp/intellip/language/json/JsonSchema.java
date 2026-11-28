package com.asdrucorp.intellip.language.json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shape of every kind of JSON file of one Minecraft version, learned from the vanilla data pack inside its server
 * jar ({@link JsonSchemaBuilder}). The game ships no JSON schema, but it ships thousands of files of each kind
 * (advancements, recipes, loot tables, worldgen …); what they contain is what the game accepts. Immutable once built.
 *
 * <p>Keyed by data pack kind id ({@code minecraft:advancement}, {@code minecraft:worldgen/biome}). Tags are not
 * learned: every tag file has the same, documented format (see {@code JsonLanguageSupport}).
 */
public final class JsonSchema {

    public static final JsonSchema EMPTY = new JsonSchema(Map.of());

    private final Map<String, Shape> roots;
    /** Every variant anywhere, by variant key: where a position is unknown, an object's type still tells its keys. */
    private final Map<String, List<Shape>> variants = new HashMap<>();
    private final int size;

    JsonSchema(Map<String, Shape> roots) {
        this.roots = Map.copyOf(roots);
        int nodes = 0;
        Deque<Shape> pending = new ArrayDeque<>(this.roots.values());
        while (!pending.isEmpty()) {
            Shape shape = pending.pop();
            nodes++;
            pending.addAll(shape.fields().values());
            shape.variants().forEach((key, variant) -> {
                variants.computeIfAbsent(key, k -> new ArrayList<>()).add(variant);
                pending.push(variant);
            });
            if (shape.items() != null) {
                pending.push(shape.items());
            }
            if (shape.any() != null) {
                pending.push(shape.any());
            }
        }
        this.size = nodes;
    }

    /** The shape of whole files of a kind, or null when vanilla has none. */
    public Shape root(String kind) {
        return roots.get(kind);
    }

    public Map<String, Shape> roots() {
        return roots;
    }

    /** Every shape of objects whose type is {@code variantKey} ({@code type=minecraft:set_count}), in any kind of file. */
    public List<Shape> variants(String variantKey) {
        return variants.getOrDefault(variantKey, List.of());
    }

    public boolean isEmpty() {
        return roots.isEmpty();
    }

    /** Number of shapes, for logging. */
    public int size() {
        return size;
    }
}
