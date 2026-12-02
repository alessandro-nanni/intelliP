package com.asdrucorp.intellip.language.nbt;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Writes {@link NbtSchemas} to JSON and reads them back, so the game's code is walked once per version
 * ({@code <cache>/<version>/entity-nbt.json}). Compounds are shared and may be recursive, so each is written once in a
 * table and referred to by its index ({@code {"c": 3}}). Bump {@link #FORMAT} when what is read changes.
 */
public final class NbtSchemaCodec {

    public static final int FORMAT = 1;

    private NbtSchemaCodec() {
    }

    public static void write(NbtSchemas schemas, Writer writer) throws IOException {
        Map<NbtType.Compound, Integer> ids = new IdentityHashMap<>();
        List<NbtType.Compound> table = new ArrayList<>();
        schemas.entities().values().forEach(compound -> index(compound, ids, table));
        schemas.blockEntities().values().forEach(compound -> index(compound, ids, table));
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        JsonArray compounds = new JsonArray();
        for (int i = 0; i < table.size(); i++) {
            NbtType.Compound compound = table.get(i);
            JsonObject object = new JsonObject();
            object.addProperty("complete", compound.complete());
            object.addProperty("strict", compound.strict());
            if (!compound.writeComplete()) {
                object.addProperty("writeComplete", false);
            }
            if (!compound.writeOnly().isEmpty()) {
                JsonArray writeOnly = new JsonArray();
                compound.writeOnly().forEach(writeOnly::add);
                object.add("writeOnly", writeOnly);
            }
            if (compound.dispatch() != null) {
                object.addProperty("dispatch", compound.dispatch().name());
            }
            JsonObject fields = new JsonObject();
            compound.fields().forEach((key, type) -> fields.add(key, encode(type, ids)));
            object.add("fields", fields);
            compounds.add(object);
        }
        root.add("compounds", compounds);
        JsonObject entities = new JsonObject();
        schemas.entities().forEach((id, compound) -> entities.addProperty(id, ids.get(compound)));
        root.add("entities", entities);
        JsonObject blockEntities = new JsonObject();
        schemas.blockEntities().forEach((id, compound) -> blockEntities.addProperty(id, ids.get(compound)));
        root.add("blockEntities", blockEntities);
        JsonObject blocks = new JsonObject();
        schemas.blocks().forEach(blocks::addProperty);
        root.add("blocks", blocks);
        writer.write(root.toString());
    }

    /** The schemas in {@code reader}, or empty when it holds another format or is broken. */
    public static Optional<NbtSchemas> read(Reader reader) {
        try {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("format") || root.get("format").getAsInt() != FORMAT) {
                return Optional.empty();
            }
            JsonArray compounds = root.getAsJsonArray("compounds");
            List<NbtType.Compound> table = new ArrayList<>();
            for (JsonElement element : compounds) {
                JsonObject object = element.getAsJsonObject();
                NbtType.Compound compound = new NbtType.Compound(object.get("complete").getAsBoolean(),
                        object.get("strict").getAsBoolean());
                if (object.has("writeComplete") && !object.get("writeComplete").getAsBoolean()) {
                    compound.writeIncomplete();
                }
                if (object.has("dispatch")) {
                    compound.dispatch(NbtType.Dispatch.valueOf(object.get("dispatch").getAsString()));
                }
                table.add(compound);
            }
            for (int i = 0; i < table.size(); i++) {
                NbtType.Compound compound = table.get(i);
                JsonObject object = compounds.get(i).getAsJsonObject();
                object.getAsJsonObject("fields").entrySet()
                        .forEach(entry -> compound.fields().put(entry.getKey(), decode(entry.getValue(), table)));
                if (object.has("writeOnly")) {
                    object.getAsJsonArray("writeOnly").forEach(key -> compound.writeOnly().add(key.getAsString()));
                }
            }
            Map<String, NbtType.Compound> entities = new LinkedHashMap<>();
            root.getAsJsonObject("entities").entrySet()
                    .forEach(entry -> entities.put(entry.getKey(), table.get(entry.getValue().getAsInt())));
            Map<String, NbtType.Compound> blockEntities = new LinkedHashMap<>();
            root.getAsJsonObject("blockEntities").entrySet()
                    .forEach(entry -> blockEntities.put(entry.getKey(), table.get(entry.getValue().getAsInt())));
            Map<String, String> blocks = new LinkedHashMap<>();
            root.getAsJsonObject("blocks").entrySet().forEach(entry -> blocks.put(entry.getKey(), entry.getValue().getAsString()));
            return Optional.of(new NbtSchemas(entities, blockEntities, blocks));
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException | NullPointerException
                 | IndexOutOfBoundsException | UnsupportedOperationException e) {
            return Optional.empty();
        }
    }

    private static void index(NbtType type, Map<NbtType.Compound, Integer> ids, List<NbtType.Compound> table) {
        List<NbtType> pending = new ArrayList<>();
        pending.add(type);
        while (!pending.isEmpty()) {
            NbtType next = pending.removeLast();
            switch (next) {
                case NbtType.Compound compound -> {
                    if (!ids.containsKey(compound)) {
                        ids.put(compound, table.size());
                        table.add(compound);
                        pending.addAll(compound.fields().values());
                    }
                }
                case NbtType.ListOf(NbtType element, boolean _) -> pending.add(element);
                case NbtType.MapOf(NbtType value) -> pending.add(value);
                default -> {
                }
            }
        }
    }

    private static JsonElement encode(NbtType type, Map<NbtType.Compound, Integer> ids) {
        JsonObject object = new JsonObject();
        switch (type) {
            case NbtType.Compound compound -> object.addProperty("c", ids.get(compound));
            case NbtType.Any _ -> {
                return new JsonPrimitive("any");
            }
            case NbtType.Text _ -> {
                return new JsonPrimitive("text");
            }
            case NbtType.Scalar(NbtType.Kind kind, boolean strict) -> {
                object.addProperty("s", kind.name());
                object.addProperty("strict", strict);
            }
            case NbtType.Ref(String registry) -> object.addProperty("ref", registry);
            case NbtType.ListOf(NbtType element, boolean strict) -> {
                object.add("list", encode(element, ids));
                object.addProperty("strict", strict);
            }
            case NbtType.MapOf(NbtType value) -> object.add("map", encode(value, ids));
        }
        return object;
    }

    private static NbtType decode(JsonElement element, List<NbtType.Compound> table) {
        if (element.isJsonPrimitive()) {
            return element.getAsString().equals("text") ? NbtType.TEXT : NbtType.ANY;
        }
        JsonObject object = element.getAsJsonObject();
        if (object.has("c")) {
            return table.get(object.get("c").getAsInt());
        }
        if (object.has("s")) {
            return new NbtType.Scalar(NbtType.Kind.valueOf(object.get("s").getAsString()), object.get("strict").getAsBoolean());
        }
        if (object.has("ref")) {
            return new NbtType.Ref(object.get("ref").getAsString());
        }
        if (object.has("list")) {
            return new NbtType.ListOf(decode(object.get("list"), table), object.get("strict").getAsBoolean());
        }
        if (object.has("map")) {
            return new NbtType.MapOf(decode(object.get("map"), table));
        }
        return NbtType.ANY;
    }
}
