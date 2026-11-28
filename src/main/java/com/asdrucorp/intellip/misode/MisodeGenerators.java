package com.asdrucorp.intellip.misode;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The generators misode offers, read from its own {@code src/config.json}, and which one edits a given file. No table
 * of ours: a generator's folder is its {@code path}, or its {@code id} when it has none ({@code loot_table},
 * {@code worldgen/biome}, {@code tags/item}), below {@code data/<ns>/}, or below {@code assets/<ns>/} for generators
 * tagged {@code assets}. Generators without a folder ({@code noPath}) and those of partner mods ({@code dependency})
 * are left out.
 */
public final class MisodeGenerators {

    public static final MisodeGenerators EMPTY = new MisodeGenerators(List.of(), List.of());

    /**
     * One misode generator.
     *
     * @param id         misode's id, e.g. {@code loot_table}, {@code tag/item}
     * @param url        page below misode's root, e.g. {@code loot-table}, {@code tags/item}
     * @param folder     folder below {@code data/<ns>/} or {@code assets/<ns>/}
     * @param assets     whether the files live in a resource pack
     * @param extension  file extension with the dot, usually {@code .json}
     * @param minVersion first Minecraft version that has it, or null
     * @param maxVersion last Minecraft version that has it, or null
     */
    public record Generator(String id, String url, String folder, boolean assets, String extension,
                            String minVersion, String maxVersion) {
    }

    private final List<Generator> generators;
    /** misode's version ids, oldest first. */
    private final List<String> versions;

    private MisodeGenerators(List<Generator> generators, List<String> versions) {
        this.generators = List.copyOf(generators);
        this.versions = List.copyOf(versions);
    }

    /** Reads misode's {@code config.json}: {@code {"versions": [{"id": …}], "generators": [{"id", "url", …}]}}. */
    public static MisodeGenerators fromConfig(JsonObject config) {
        List<String> versions = new ArrayList<>();
        if (config.has("versions")) {
            for (JsonElement version : config.getAsJsonArray("versions")) {
                versions.add(version.getAsJsonObject().get("id").getAsString());
            }
        }
        List<Generator> generators = new ArrayList<>();
        if (config.has("generators")) {
            for (JsonElement element : config.getAsJsonArray("generators")) {
                JsonObject gen = element.getAsJsonObject();
                if (flag(gen, "noPath") || gen.has("dependency") || !gen.has("id") || !gen.has("url")) {
                    continue;
                }
                String id = gen.get("id").getAsString();
                boolean assets = gen.has("tags") && gen.getAsJsonArray("tags").asList().stream()
                        .anyMatch(tag -> tag.getAsString().equals("assets"));
                generators.add(new Generator(id, gen.get("url").getAsString(),
                        string(gen, "path", id), assets, string(gen, "ext", ".json"),
                        string(gen, "minVersion", null), string(gen, "maxVersion", null)));
            }
        }
        return new MisodeGenerators(generators, versions);
    }

    public boolean isEmpty() {
        return generators.isEmpty();
    }

    /**
     * The generator that edits the file at {@code path} (any path, any separators) in Minecraft {@code version}: the
     * innermost {@code data/} or {@code assets/} folder followed by {@code <ns>/<folder>/…<name><extension>}, the
     * longest folder winning ({@code worldgen/biome} over {@code worldgen}). {@code version} may be null or unknown to
     * misode; then every generator counts.
     */
    public Optional<Generator> find(String path, String version) {
        if (path == null) {
            return Optional.empty();
        }
        String[] parts = path.replace('\\', '/').split("/");
        for (int i = parts.length - 4; i >= 0; i--) {
            boolean assets = parts[i].equals("assets");
            if (!assets && !parts[i].equals("data")) {
                continue;
            }
            String rest = String.join("/", List.of(parts).subList(i + 2, parts.length));
            Generator best = null;
            for (Generator gen : generators) {
                if (gen.assets() == assets && rest.startsWith(gen.folder() + "/") && rest.endsWith(gen.extension())
                        && available(gen, version)
                        && (best == null || gen.folder().length() > best.folder().length())) {
                    best = gen;
                }
            }
            if (best != null) {
                return Optional.of(best);
            }
        }
        return Optional.empty();
    }

    /** {@code version} if misode knows it, for its {@code ?version=} parameter. */
    public Optional<String> knownVersion(String version) {
        return version != null && versions.contains(version) ? Optional.of(version) : Optional.empty();
    }

    private boolean available(Generator gen, String version) {
        int current = version == null ? -1 : versions.indexOf(version);
        if (current < 0) {
            return true;
        }
        int min = gen.minVersion() == null ? -1 : versions.indexOf(gen.minVersion());
        int max = gen.maxVersion() == null ? -1 : versions.indexOf(gen.maxVersion());
        return (min < 0 || current >= min) && (max < 0 || current <= max);
    }

    private static boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).getAsBoolean();
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : fallback;
    }
}
