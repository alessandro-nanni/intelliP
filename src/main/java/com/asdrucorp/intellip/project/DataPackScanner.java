package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Lists the files of the data packs in a project folder, so the editor can suggest the project's functions,
 * advancements, loot tables, tags and so on. A data pack is a folder with a {@code pack.mcmeta} and a {@code data/}
 * folder: the project folder itself, or one of its direct sub folders ({@code datapack/} in a new project).
 *
 * <p>Only names are read. Symbolic links and junctions are not followed.
 */
public final class DataPackScanner {

    /** A project with more files than this in its data packs is only partly indexed. */
    static final int MAX_FILES = 200_000;

    /**
     * @param files       every file below the packs' {@code data/} folders, relative to {@code data/} with {@code /}
     *                    separators ({@code my_pack/function/tick.mcfunction})
     * @param directories the folders whose changes can change {@link #files}: the project folder, the packs, and
     *                    every folder below their {@code data/}
     * @param packs       the data pack folders, in the order their files were listed
     */
    public record Result(List<String> files, Set<Path> directories, List<Path> packs) {
        public Result {
            files = List.copyOf(files);
            directories = Set.copyOf(directories);
            packs = List.copyOf(packs);
        }
    }

    public Result scan(Path projectRoot) throws IOException {
        Path root = projectRoot.toAbsolutePath().normalize();
        List<String> files = new ArrayList<>();
        Set<Path> directories = new LinkedHashSet<>();
        directories.add(root);
        List<Path> packs = dataPacks(root);
        for (Path pack : packs) {
            directories.add(pack);
            walk(pack.resolve("data"), files, directories);
        }
        return new Result(files, directories, packs);
    }

    /** The project folder if it is a data pack, otherwise its direct sub folders that are. */
    static List<Path> dataPacks(Path root) throws IOException {
        if (isDataPack(root)) {
            return List.of(root);
        }
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(root)) {
            return children.filter(DataPackScanner::isDataPack).sorted().toList();
        }
    }

    private static boolean isDataPack(Path folder) {
        return Files.isRegularFile(folder.resolve("pack.mcmeta")) && Files.isDirectory(folder.resolve("data"));
    }

    private static void walk(Path data, List<String> files, Set<Path> directories) throws IOException {
        Files.walkFileTree(data, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (attrs.isOther() || attrs.isSymbolicLink()) {
                    // A junction reports as "other" on Windows; never descend into links.
                    return dir.equals(data) ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
                }
                directories.add(dir);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    files.add(data.relativize(file).toString().replace('\\', '/'));
                }
                return files.size() >= MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                // Unreadable entries (permissions, a file deleted mid-walk) are skipped.
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
