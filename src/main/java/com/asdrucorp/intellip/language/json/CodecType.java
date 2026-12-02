package com.asdrucorp.intellip.language.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one of the game's codecs reads, as far as JSON support cares: an object with named fields, a list, a map, a
 * reference to a registry or data pack kind, or a plain value. Read from the server jar's code
 * ({@link com.asdrucorp.intellip.language.bytecode.GameCodecs}) and used by {@link JsonSchemaBuilder} to fill in what the
 * vanilla files never show: fields vanilla leaves out ({@code rewards.function} of an advancement) and the kind a string
 * names where vanilla wrote none.
 *
 * <p>{@link Record}s form a graph (codecs are recursive), so walking it must be depth-limited.
 */
public sealed interface CodecType {

    CodecType UNKNOWN = new Unknown();
    /** A text component ({@code ComponentSerialization.CODEC}): a string, a list of components or an object. */
    CodecType TEXT = new Text();

    record Unknown() implements CodecType {
    }

    /** A text component wherever the game's code reads one; its fields come from {@code GameComponents}. */
    record Text() implements CodecType {
    }

    /**
     * A plain value.
     *
     * @param types      a bit set of {@link Shape#STRING}, {@link Shape#NUMBER}, {@link Shape#BOOLEAN}
     * @param identifier whether the value is a namespaced id with no registry behind it ({@code Identifier.CODEC})
     */
    record Plain(int types, boolean identifier) implements CodecType {
    }

    /**
     * An id of a registry or data pack kind ({@code minecraft:item}, {@code minecraft:loot_table}, {@code function}).
     *
     * @param tags whether {@code #tag} is accepted
     */
    record Ref(String kind, boolean tags) implements CodecType {
    }

    record ListOf(CodecType element) implements CodecType {
    }

    /** An object keyed by free names ({@code Codec.unboundedMap}). */
    record MapOf(CodecType value) implements CodecType {
    }

    /**
     * An object keyed by the entries of a registry ({@code Codec.dispatchedMap(registry.byNameCodec(), …)}: an entity
     * predicate is keyed by entity sub predicate types, a data component patch by component types), each entry's value
     * read by that entry's own codec.
     */
    record KeyedMap(Ref keys) implements CodecType {
    }

    /** Any of several forms ({@code Codec.either}, a registry entry or its inline value …). */
    record Union(List<CodecType> members) implements CodecType {
    }

    /** An object whose {@code key} names its type, each type with fields of its own; the types are an id of {@code type}. */
    record Dispatch(String key, CodecType type) implements CodecType {
    }

    /**
     * Fields of several kinds, exactly one of which an object has ({@code ComponentSerialization.createLegacyComponentMatcher}:
     * the kind is named by {@code key} or recognized by its fields). Inside a record its fields are all optional.
     */
    record Variants(String key, Map<String, CodecType> variants) implements CodecType {
    }

    /**
     * An object with fixed fields ({@code RecordCodecBuilder}). Fields are filled in after creation, so recursive codecs
     * can point at themselves.
     *
     * @param name     where it was read from ({@code net/minecraft/advancements/AdvancementRewards.lambda$static$0}), for logs
     * @param optional the fields that may be left out ({@code optionalFieldOf}); the others ({@code fieldOf}) are required
     */
    record Record(String name, Map<String, CodecType> fields, Set<String> optional) implements CodecType {

        public Record(String name) {
            this(name, new LinkedHashMap<>(), new LinkedHashSet<>());
        }

        public Record(String name, Map<String, CodecType> fields) {
            this(name, fields, new LinkedHashSet<>());
        }

        /** The fields that must be there. */
        public List<String> required() {
            return fields.keySet().stream().filter(field -> !optional.contains(field)).toList();
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        public String toString() {
            return "Record[" + name + " " + fields.keySet() + "]";
        }
    }

    /** {@code a | b}, flattening unions and dropping unknowns; {@link #UNKNOWN} when nothing is left. */
    static CodecType union(List<CodecType> types) {
        List<CodecType> members = new ArrayList<>();
        for (CodecType type : types) {
            if (type instanceof Union(List<CodecType> inner)) {
                inner.forEach(t -> {
                    if (!members.contains(t)) {
                        members.add(t);
                    }
                });
            } else if (!(type instanceof Unknown) && !members.contains(type)) {
                members.add(type);
            }
        }
        return members.isEmpty() ? UNKNOWN : members.size() == 1 ? members.getFirst() : new Union(List.copyOf(members));
    }
}
