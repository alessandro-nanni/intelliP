package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.json.CodecType;

import java.util.List;
import java.util.Map;

/**
 * What the game's text component codec accepts, read from the server jar
 * ({@link com.asdrucorp.intellip.language.bytecode.GameComponents}): the kinds of content a component can have
 * ({@code text}, {@code translatable}, {@code score} …) with their fields, the fields every component shares
 * ({@code extra}), the style fields ({@code color}, {@code bold}, {@code click_event} …) and, for the style fields that
 * name their own type ({@code click_event}, {@code hover_event}), the fields of each action. Empty when the jar could not
 * be read; then components are not checked.
 *
 * @param typeKey  the key a component names its content type with ({@code type})
 * @param contents the fields of each content type, by type id ({@code text}, {@code translatable} …)
 * @param shared   the fields of every component whatever its content ({@code extra})
 * @param style    the style fields, which also make up a {@code style} argument
 * @param tagged   for style fields whose object names its type ({@code click_event}): that key and each type's fields
 */
public record ComponentInfo(String typeKey, Map<String, CodecType.Record> contents, CodecType.Record shared,
                            CodecType.Record style, Map<String, Tagged> tagged) {

    public static final ComponentInfo EMPTY = new ComponentInfo("type", Map.of(), new CodecType.Record("shared"),
            new CodecType.Record("style"), Map.of());

    public ComponentInfo {
        contents = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(contents));
        tagged = Map.copyOf(tagged);
    }

    /**
     * An object that names its type with {@code key} ({@code "action": "open_url"}) and has fields of that type.
     *
     * @param types    every type the game knows, in order
     * @param variants the fields of the types whose codec could be read; the others are not checked
     */
    public record Tagged(String key, List<String> types, Map<String, CodecType.Record> variants) {

        public Tagged {
            types = List.copyOf(types);
            variants = Map.copyOf(variants);
        }
    }

    /** Whether nothing was read: text components then cannot be checked. */
    public boolean isEmpty() {
        return contents.isEmpty();
    }
}
