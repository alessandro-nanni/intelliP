package com.asdrucorp.intellip.language;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * The files of one or more {@code data/} folders, as paths relative to {@code data/}:
 * {@code minecraft/advancement/story/root.json}, {@code my_pack/function/tick.mcfunction}. Immutable.
 *
 * <p>Contents know nothing about which folder holds what; a {@link DataPackLayout} asks for the ids in a folder
 * with {@link #ids}. That keeps one index for every version: the vanilla data pack inside the server jar and the
 * project's own packs are read the same way.
 */
public final class DataPackContents {

    public static final DataPackContents EMPTY = new DataPackContents(new TreeSet<>());

    /** {@code <path below the namespace> NUL <namespace>}, sorted so a folder's files are one range. */
    private final NavigableSet<String> entries;

    private DataPackContents(NavigableSet<String> entries) {
        this.entries = Collections.unmodifiableNavigableSet(entries);
    }

    /** Indexes paths relative to {@code data/}; {@code \} separators are accepted. Paths without a namespace folder are ignored. */
    public static DataPackContents of(Collection<String> paths) {
        TreeSet<String> entries = new TreeSet<>();
        for (String raw : paths) {
            String path = raw.replace('\\', '/');
            int slash = path.indexOf('/');
            if (slash <= 0 || slash == path.length() - 1) {
                continue;
            }
            entries.add(path.substring(slash + 1) + '\0' + path.substring(0, slash));
        }
        return entries.isEmpty() ? EMPTY : new DataPackContents(entries);
    }

    /** Both contents together. A resource in both (a pack overriding vanilla) is listed once. */
    public DataPackContents plus(DataPackContents other) {
        if (other.entries.isEmpty()) {
            return this;
        }
        if (entries.isEmpty()) {
            return other;
        }
        TreeSet<String> merged = new TreeSet<>(entries);
        merged.addAll(other.entries);
        return new DataPackContents(merged);
    }

    /** Whether the file at {@code path} (relative to {@code data/}, {@code /} separators) is part of these contents. */
    public boolean contains(String path) {
        int slash = path.indexOf('/');
        return slash > 0 && entries.contains(path.substring(slash + 1) + '\0' + path.substring(0, slash));
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /**
     * Resource ids of the files in {@code folder} (below each namespace, may contain {@code /}) and its sub folders
     * that end in {@code extension}: {@code ids("advancement", ".json") -> [minecraft:story/root, ...]}. Files whose
     * name is not a valid resource location are left out, like the game does. Sorted, without duplicates.
     */
    public List<String> ids(String folder, String extension) {
        String from = folder + "/";
        // '0' is the character after '/', so this range is exactly the paths that start with "folder/".
        NavigableSet<String> range = entries.subSet(from, true, folder + "0", false);
        TreeSet<String> ids = new TreeSet<>();
        for (String entry : range) {
            int nul = entry.indexOf('\0');
            String path = entry.substring(0, nul);
            if (!path.endsWith(extension) || path.length() <= from.length() + extension.length()) {
                continue;
            }
            String namespace = entry.substring(nul + 1);
            String name = path.substring(from.length(), path.length() - extension.length());
            if (isValidNamespace(namespace) && isValidPath(name)) {
                ids.add(namespace + ":" + name);
            }
        }
        return List.copyOf(ids);
    }

    private static boolean isValidNamespace(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            char c = namespace.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.')) {
                return false;
            }
        }
        return !namespace.isEmpty();
    }

    private static boolean isValidPath(String path) {
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '/')) {
                return false;
            }
        }
        return !path.isEmpty() && !path.startsWith("/") && !path.endsWith("/") && !path.contains("//");
    }
}
