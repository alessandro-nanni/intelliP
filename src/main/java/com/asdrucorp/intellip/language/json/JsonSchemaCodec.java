package com.asdrucorp.intellip.language.json;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Reads and writes a {@link JsonSchema}, so it is learned once per Minecraft version and cached next to the version's
 * reports. Compact keys: {@code n} count, {@code t} types, {@code s} strings, {@code m} many strings, {@code f} fields,
 * {@code v} variants, {@code i} items, {@code a} any value of a map, {@code r} reference as
 * {@code [id, registry, tags, strict]}.
 */
public final class JsonSchemaCodec {

    /** Bumped whenever learning changes, so caches of older builds are learned again. */
    public static final int FORMAT = 6;

    private JsonSchemaCodec() {
    }

    public static void write(JsonSchema schema, Writer out) throws IOException {
        JsonWriter writer = new JsonWriter(out);
        writer.beginObject();
        writer.name("format").value(FORMAT);
        writer.name("roots").beginObject();
        for (Map.Entry<String, Shape> root : new TreeMap<>(schema.roots()).entrySet()) {
            writer.name(root.getKey());
            write(root.getValue(), writer);
        }
        writer.endObject();
        writer.name("tables").beginObject();
        for (Map.Entry<String, Map<String, Shape>> table : new TreeMap<>(schema.tables()).entrySet()) {
            writer.name(table.getKey());
            writeMap(new TreeMap<>(table.getValue()), writer);
        }
        writer.endObject();
        writer.endObject();
        writer.flush();
    }

    private static void write(Shape shape, JsonWriter writer) throws IOException {
        writer.beginObject();
        writer.name("n").value(shape.count);
        writer.name("t").value(shape.types);
        if (shape.strings != null) {
            writer.name("s").beginArray();
            for (String string : shape.strings) {
                writer.value(string);
            }
            writer.endArray();
        }
        if (shape.manyStrings) {
            writer.name("m").value(true);
        }
        if (shape.fields != null) {
            writer.name("f");
            writeMap(shape.fields, writer);
        }
        if (shape.variants != null) {
            writer.name("v");
            writeMap(shape.variants, writer);
        }
        if (shape.items != null) {
            writer.name("i");
            write(shape.items, writer);
        }
        if (shape.any != null) {
            writer.name("a");
            write(shape.any, writer);
        }
        if (shape.dispatchRegistry != null) {
            writer.name("d").beginArray().value(shape.dispatchKey).value(shape.dispatchRegistry).endArray();
        }
        if (shape.reference != null) {
            Reference reference = shape.reference;
            writer.name("r").beginArray().value(reference.id()).value(reference.registry()).value(reference.tags())
                    .value(reference.strict()).endArray();
        }
        writer.endObject();
    }

    private static void writeMap(Map<String, Shape> shapes, JsonWriter writer) throws IOException {
        writer.beginObject();
        for (Map.Entry<String, Shape> entry : shapes.entrySet()) {
            writer.name(entry.getKey());
            write(entry.getValue(), writer);
        }
        writer.endObject();
    }

    /** The schema in {@code in}, or empty if it was written by a build with another {@link #FORMAT}. */
    public static Optional<JsonSchema> read(Reader in) throws IOException {
        JsonReader reader = new JsonReader(in);
        int format = -1;
        Map<String, Shape> roots = new HashMap<>();
        Map<String, Map<String, Shape>> tables = new HashMap<>();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (name.equals("format")) {
                format = reader.nextInt();
                if (format != FORMAT) {
                    return Optional.empty();
                }
            } else if (name.equals("roots")) {
                roots = readMap(reader);
            } else if (name.equals("tables")) {
                reader.beginObject();
                while (reader.hasNext()) {
                    tables.put(reader.nextName(), readMap(reader));
                }
                reader.endObject();
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();
        return format == FORMAT ? Optional.of(new JsonSchema(roots, tables)) : Optional.empty();
    }

    private static Map<String, Shape> readMap(JsonReader reader) throws IOException {
        Map<String, Shape> shapes = new TreeMap<>();
        reader.beginObject();
        while (reader.hasNext()) {
            shapes.put(reader.nextName(), readShape(reader));
        }
        reader.endObject();
        return shapes;
    }

    private static Shape readShape(JsonReader reader) throws IOException {
        Shape shape = new Shape();
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "n" -> shape.count = reader.nextInt();
                case "t" -> shape.types = reader.nextInt();
                case "s" -> {
                    shape.strings = new LinkedHashSet<>();
                    reader.beginArray();
                    while (reader.hasNext()) {
                        shape.strings.add(reader.nextString());
                    }
                    reader.endArray();
                }
                case "m" -> shape.manyStrings = reader.nextBoolean();
                case "f" -> shape.fields = readMap(reader);
                case "v" -> shape.variants = readMap(reader);
                case "i" -> shape.items = readShape(reader);
                case "a" -> shape.any = readShape(reader);
                case "d" -> {
                    reader.beginArray();
                    shape.dispatchKey = reader.nextString();
                    shape.dispatchRegistry = reader.nextString();
                    reader.endArray();
                }
                case "r" -> {
                    reader.beginArray();
                    String id = reader.nextString();
                    boolean registry = reader.nextBoolean();
                    boolean tags = reader.nextBoolean();
                    boolean strict = reader.nextBoolean();
                    while (reader.peek() != JsonToken.END_ARRAY) {
                        reader.skipValue();
                    }
                    reader.endArray();
                    shape.reference = new Reference(id, registry, tags, strict);
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return shape;
    }
}
