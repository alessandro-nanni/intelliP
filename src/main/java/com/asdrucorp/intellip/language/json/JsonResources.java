package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.RegistryData;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * What JSON support knows about one Minecraft version beyond its data pack files: the registries of
 * {@code registries.json} and the {@link JsonSchema} learned from the vanilla data pack. Immutable; shared by every
 * JSON file of the version.
 */
public final class JsonResources {

    public static final JsonResources EMPTY = new JsonResources(RegistryData.EMPTY, JsonSchema.EMPTY);

    private final RegistryData registries;
    private final JsonSchema schema;
    private final ConcurrentMap<String, Set<String>> entrySets = new ConcurrentHashMap<>();

    public JsonResources(RegistryData registries, JsonSchema schema) {
        this.registries = registries;
        this.schema = schema;
    }

    public RegistryData registries() {
        return registries;
    }

    public JsonSchema schema() {
        return schema;
    }

    /** Whether {@code id} (with namespace) is an entry of {@code registry}. */
    boolean isEntry(String registry, String id) {
        return entrySets.computeIfAbsent(registry, r -> new HashSet<>(registries.entries(r))).contains(id);
    }
}
