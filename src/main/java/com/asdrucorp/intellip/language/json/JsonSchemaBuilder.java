package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.RegistryData;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Learns a {@link JsonSchema} from the vanilla data pack: {@link #add} every JSON file of the {@code data/} folder of the
 * game jar, then {@link #build} with the version's registries.
 *
 * <p>Each file is merged into the shape of its kind ({@link DataPackLayout#locate}), position by position. When all
 * files are in, every position that holds strings is matched against the registries of {@code registries.json} and
 * the vanilla resources of every data pack kind: a position whose strings are (nearly) all items names the item
 * registry, one whose strings are loot tables names loot tables. That is what lets completion offer every item where
 * vanilla wrote a few, and every recipe serializer where vanilla wrote {@code "type": "minecraft:crafting_shaped"}.
 *
 * <p>Not thread-safe; build once on a worker thread.
 */
public final class JsonSchemaBuilder {

    /** Deeper values are not learned (deep worldgen trees); the variant index still covers them. */
    static final int MAX_DEPTH = 48;
    /** An object position with more keys than this, most of them rare, is a map of free names. */
    static final int MAP_KEYS = 48;

    private final DataPackLayout layout;
    private final Map<String, Shape> roots = new HashMap<>();
    /** The shape of an item's data components, from the data generator's item components report. */
    private final Shape itemComponents = new Shape();
    private List<CodecType.Record> codecRecords = List.of();
    private Map<String, CodecType> codecRoots = Map.of();
    private Map<String, Map<String, CodecType>> codecVariants = Map.of();
    private int files;

    public JsonSchemaBuilder(DataPackLayout layout) {
        this.layout = layout;
    }

    /**
     * Learns one vanilla file. Tags and files outside a kind folder are ignored.
     *
     * @param dataPath the file's path relative to {@code data/}, e.g. {@code minecraft/loot_table/blocks/stone.json}
     */
    public void add(String dataPath, JsonElement json) {
        if (!dataPath.endsWith(".json")) {
            return;
        }
        layout.locate(dataPath).filter(file -> !file.tag()).ifPresent(file -> {
            merge(roots.computeIfAbsent(file.kind().id(), k -> new Shape()), json, 0);
            files++;
        });
    }

    /**
     * Learns the default data components of one item: the {@code components} object of a file of the data generator's
     * {@code reports/minecraft/components/item/} folder. Every {@code components} object in the learned files then
     * knows every component and its value shape (vanilla loot tables alone only ever set a few). Defaults show what a
     * component looks like, not what it must be, so they never make a position strict.
     */
    public void addItemComponents(JsonElement components) {
        merge(itemComponents, components, 0);
    }

    /**
     * Adds what the game's codecs say ({@link com.asdrucorp.intellip.language.bytecode.GameCodecs}): every record codec
     * and the root codec of the kinds the code pairs with one. After learning, each learned object is paired with its
     * record and gets the fields and references vanilla never shows ({@link CodecAligner}); kinds without vanilla files
     * get a root from their codec.
     */
    public void addCodecs(List<CodecType.Record> records, Map<String, CodecType> roots) {
        addCodecs(records, roots, Map.of());
    }

    /**
     * Like {@link #addCodecs(List, Map)}, with the codec of each type of the game's dispatching codecs, by type registry
     * then type id: they become the schema's variant tables, so an object of type {@code minecraft:add} in a float
     * provider is read as a float provider's {@code add}, wherever it is.
     */
    public void addCodecs(List<CodecType.Record> records, Map<String, CodecType> roots,
                          Map<String, Map<String, CodecType>> variants) {
        this.codecRecords = List.copyOf(records);
        this.codecRoots = Map.copyOf(roots);
        this.codecVariants = Map.copyOf(variants);
    }

    /** Number of files learned so far. */
    public int files() {
        return files;
    }

    /**
     * The schema of everything added, with the strings of each position matched against {@code registries} and the
     * vanilla resources in {@code vanilla}.
     */
    public JsonSchema build(RegistryData registries, DataResources vanilla) {
        Resolver resolver = new Resolver(registries, vanilla);
        Set<Shape> done = Collections.newSetFromMap(new IdentityHashMap<>());
        if (itemComponents.count > 0) {
            markDefaults(itemComponents);
            List<Shape> targets = new ArrayList<>();
            roots.values().forEach(root -> componentMaps(root, targets));
            targets.forEach(target -> target.mergeFrom(itemComponents));
        }
        for (Map.Entry<String, Shape> root : roots.entrySet()) {
            collapseMaps(root.getValue());
            resolve(root.getValue(), "", resolver, done);
        }
        Map<String, Map<String, Shape>> tables = Map.of();
        if (!codecRecords.isEmpty() || !codecRoots.isEmpty() || !codecVariants.isEmpty()) {
            CodecAligner aligner = new CodecAligner(codecRecords, codecRoots, codecVariants, registries, layout);
            aligner.align(roots);
            aligner.addMissingRoots(roots);
            tables = aligner.tables();
        }
        return new JsonSchema(roots, tables);
    }

    private static void markDefaults(Shape shape) {
        shape.defaults = true;
        children(shape).forEach(JsonSchemaBuilder::markDefaults);
    }

    /** Collects every {@code components} object below {@code shape}. */
    private static void componentMaps(Shape shape, List<Shape> found) {
        if (shape.fields != null) {
            Shape components = shape.fields.get("components");
            if (components != null && components.has(Shape.OBJECT)) {
                found.add(components);
            }
        }
        children(shape).forEach(child -> componentMaps(child, found));
    }

    private static List<Shape> children(Shape shape) {
        List<Shape> children = new ArrayList<>();
        if (shape.fields != null) {
            children.addAll(shape.fields.values());
        }
        if (shape.variants != null) {
            children.addAll(shape.variants.values());
        }
        if (shape.items != null) {
            children.add(shape.items);
        }
        if (shape.any != null) {
            children.add(shape.any);
        }
        return children;
    }

    /**
     * Turns objects keyed by free names (advancement criteria are named by each advancement) into one "any key" shape,
     * so completion does not offer thousands of vanilla names as keys. Keys that are mostly rare mark such a map.
     */
    private static void collapseMaps(Shape shape) {
        if (shape.fields != null) {
            shape.fields.values().forEach(JsonSchemaBuilder::collapseMaps);
            long rare = shape.fields.values().stream().filter(field -> field.count <= 2).count();
            if (shape.fields.size() > MAP_KEYS && rare * 2 > shape.fields.size()) {
                Shape any = shape.anyValue();
                shape.fields.values().forEach(any::mergeFrom);
                shape.fields = null;
            }
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(JsonSchemaBuilder::collapseMaps);
        }
        if (shape.items != null) {
            collapseMaps(shape.items);
        }
        if (shape.any != null) {
            collapseMaps(shape.any);
        }
    }

    private static void merge(Shape shape, JsonElement json, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        shape.count++;
        if (json.isJsonObject()) {
            shape.types |= Shape.OBJECT;
            String variant = Discriminators.of(json.getAsJsonObject());
            Shape target = shape;
            if (variant != null) {
                target = shape.variant(variant);
                target.count++;
                target.types |= Shape.OBJECT;
            }
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                merge(target.field(entry.getKey()), entry.getValue(), depth + 1);
            }
        } else if (json.isJsonArray()) {
            shape.types |= Shape.ARRAY;
            Shape items = shape.elements();
            for (JsonElement element : json.getAsJsonArray()) {
                merge(items, element, depth + 1);
            }
        } else if (json.isJsonNull()) {
            shape.types |= Shape.NULL;
        } else {
            JsonPrimitive primitive = json.getAsJsonPrimitive();
            if (primitive.isString()) {
                shape.types |= Shape.STRING;
                shape.addString(primitive.getAsString());
            } else if (primitive.isNumber()) {
                shape.types |= Shape.NUMBER;
            } else {
                shape.types |= Shape.BOOLEAN;
            }
        }
    }

    /** Sets the references of {@code shape} and below; {@code key} is the key the shape is the value of. */
    private static void resolve(Shape shape, String key, Resolver resolver, Set<Shape> done) {
        if (shape.variants != null) {
            // A type key is matched on the types of all variants together, not on each variant's single value.
            Map<String, List<String>> values = new LinkedHashMap<>();
            for (String variant : shape.variants.keySet()) {
                values.computeIfAbsent(Discriminators.keyOf(variant), k -> new ArrayList<>())
                        .add(Discriminators.valueOf(variant));
            }
            for (Map.Entry<String, List<String>> entry : values.entrySet()) {
                Reference reference = resolver.reference(entry.getKey(), entry.getValue());
                for (Map.Entry<String, Shape> variant : shape.variants.entrySet()) {
                    Shape typeField = variant.getValue().fields == null ? null
                            : variant.getValue().fields.get(entry.getKey());
                    if (typeField != null && Discriminators.keyOf(variant.getKey()).equals(entry.getKey())) {
                        typeField.reference = typeField.defaults ? lenient(reference) : reference;
                        done.add(typeField);
                    }
                }
            }
        }
        if (shape.strings != null && !done.contains(shape)) {
            Reference reference = resolver.reference(key, shape.strings);
            shape.reference = shape.defaults ? lenient(reference) : reference;
        }
        if (shape.fields != null) {
            shape.fields.forEach((name, field) -> resolve(field, name, resolver, done));
        }
        if (shape.variants != null) {
            shape.variants.values().forEach(variant -> resolve(variant, key, resolver, done));
        }
        if (shape.items != null) {
            resolve(shape.items, key, resolver, done);
        }
        if (shape.any != null) {
            resolve(shape.any, key, resolver, done);
        }
    }

    private static Reference lenient(Reference reference) {
        return reference == null ? null
                : new Reference(reference.id(), reference.registry(), reference.tags(), false);
    }

    /** Matches the strings of a position against every registry and data pack kind. */
    static final class Resolver {

        private static final Pattern ID = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");

        private record Source(String id, boolean registry, int size, String name) {
        }

        private final Map<String, List<Source>> elements = new HashMap<>();
        private final Map<String, List<Source>> tags = new HashMap<>();

        Resolver(RegistryData registries, DataResources vanilla) {
            for (Map.Entry<String, List<String>> registry : registries.registries().entrySet()) {
                Source source = source(registry.getKey(), true, registry.getValue().size());
                index(elements, registry.getValue(), source);
                index(tags, vanilla.tags(registry.getKey()), source);
            }
            for (DataPackLayout.Kind kind : vanilla.layout().kinds()) {
                if (registries.registries().containsKey(kind.id())) {
                    continue;
                }
                List<String> ids = vanilla.elements(kind.id());
                List<String> kindTags = vanilla.tags(kind.id());
                if (!ids.isEmpty() || !kindTags.isEmpty()) {
                    Source source = source(kind.id(), false, ids.size());
                    index(elements, ids, source);
                    index(tags, kindTags, source);
                }
            }
        }

        private static Source source(String id, boolean registry, int size) {
            String path = id.substring(id.indexOf(':') + 1);
            return new Source(id, registry, size, path.substring(path.lastIndexOf('/') + 1));
        }

        private static void index(Map<String, List<Source>> index, List<String> ids, Source source) {
            for (String id : ids) {
                index.computeIfAbsent(id, k -> new ArrayList<>(1)).add(source);
            }
        }

        /**
         * The registry or kind (nearly) all of {@code values} belong to, or null.
         *
         * @param key  the key the values are written under, which breaks ties ({@code "item"} prefers items to blocks)
         */
        Reference reference(String key, Collection<String> values) {
            Map<Source, Integer> scores = new HashMap<>();
            int idLike = 0;
            boolean sawTag = false;
            for (String value : values) {
                boolean tag = value.startsWith("#");
                String id = tag ? value.substring(1) : value;
                if (!ID.matcher(id).matches()) {
                    continue;
                }
                idLike++;
                sawTag |= tag;
                List<Source> found = (tag ? tags : elements).get(RegistryData.normalize(id));
                if (found != null) {
                    for (Source source : found) {
                        scores.merge(source, 1, Integer::sum);
                    }
                }
            }
            if (idLike == 0 || idLike * 2 < values.size() || scores.isEmpty()) {
                return null;
            }
            String singular = key.endsWith("s") ? key.substring(0, key.length() - 1) : key;
            Source best = scores.keySet().stream().max(Comparator
                    .<Source>comparingInt(scores::get)
                    .thenComparing(source -> source.name().equals(key) || source.name().equals(singular)
                            || source.name().equals(singular + "_type"))
                    .thenComparing(Source::registry)
                    .thenComparingInt(Source::size)).orElseThrow();
            int score = scores.get(best);
            if (score * 10 < idLike * 9) {
                return null;
            }
            // Strict only when every vanilla string here is a known entry or tag: then an unknown one is a mistake.
            return new Reference(best.id(), best.registry(), sawTag, best.registry() && score == values.size());
        }
    }
}
