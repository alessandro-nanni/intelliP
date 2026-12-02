package com.asdrucorp.intellip.language.json;

import java.util.Optional;

/**
 * The kind of a resource pack JSON file, by the folder it is in below its namespace: {@code assets/demo/models/item/a.json}
 * is a {@code assets/models} file, {@code assets/demo/items/a.json} an {@code assets/items} file. The folders are the
 * ones the game's client jar has ({@code models}, {@code items}, {@code blockstates}, {@code atlases}, {@code equipment} …);
 * nothing here lists them. Kinds are prefixed so they never meet a data pack kind ({@code minecraft:…}, {@code function}).
 */
public final class AssetKinds {

    public static final String PREFIX = "assets/";

    private AssetKinds() {
    }

    /** The kind of a file given relative to {@code assets/} ({@code minecraft/models/block/stone.json}). */
    public static Optional<String> ofAssetPath(String assetPath) {
        String path = assetPath.replace('\\', '/');
        int namespaceEnd = path.indexOf('/');
        int folderEnd = namespaceEnd < 0 ? -1 : path.indexOf('/', namespaceEnd + 1);
        if (folderEnd < 0) {
            return Optional.empty();
        }
        return Optional.of(PREFIX + path.substring(namespaceEnd + 1, folderEnd));
    }

    /** The kind of a file given by its full path, if it is inside an {@code assets/} folder. */
    public static Optional<String> ofFile(String path) {
        if (path == null) {
            return Optional.empty();
        }
        String normalized = path.replace('\\', '/');
        int assets = normalized.lastIndexOf("/assets/");
        int start = assets >= 0 ? assets + "/assets/".length() : normalized.startsWith("assets/") ? "assets/".length() : -1;
        return start < 0 ? Optional.empty() : ofAssetPath(normalized.substring(start));
    }

    /** {@code assets/models -> models}; null for a kind that is not an asset kind. */
    public static String folder(String kind) {
        return kind != null && kind.startsWith(PREFIX) ? kind.substring(PREFIX.length()) : null;
    }
}
