package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Links a pack folder from the project into Minecraft (a world's {@code datapacks/}, the game's
 * {@code resourcepacks/}) so the game always sees the files being edited.
 *
 * <p>A symbolic link is tried first. Creating one on Windows needs Developer Mode or admin rights, so on Windows
 * a directory junction ({@code mklink /J}) is used when that fails: junctions need no privileges.
 */
public final class PackLinker {

    public enum LinkKind {
        SYMBOLIC_LINK("symbolic link"), JUNCTION("junction");

        private final String label;

        LinkKind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final boolean windows;

    public PackLinker() {
        this(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
    }

    PackLinker(boolean windows) {
        this.windows = windows;
    }

    /** Creates {@code link} pointing at the {@code target} folder. Fails if anything already exists at {@code link}. */
    public LinkKind link(Path link, Path target) throws IOException, InterruptedException {
        if (Files.exists(link, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(link.toString(), null, "already exists");
        }
        Path absoluteTarget = target.toAbsolutePath().normalize();
        Files.createDirectories(link.toAbsolutePath().getParent());
        try {
            Files.createSymbolicLink(link, absoluteTarget);
            return LinkKind.SYMBOLIC_LINK;
        } catch (IOException | UnsupportedOperationException e) {
            if (!windows) {
                throw e instanceof IOException io ? io : new IOException("Symbolic links are not supported here", e);
            }
            createJunction(link, absoluteTarget);
            return LinkKind.JUNCTION;
        }
    }

    /**
     * Minecraft (1.20+) refuses to load a world that contains symbolic links unless their target is listed in
     * {@code <game dir>/allowed_symlinks.txt}. Adds {@code target} as a plain path line, which the game matches
     * as a path prefix. Returns false if the target was already listed.
     */
    public boolean allowSymlinkTarget(Path gameDirectory, Path target) throws IOException {
        Path file = gameDirectory.resolve("allowed_symlinks.txt");
        String entry = target.toAbsolutePath().normalize().toString();
        String existing = Files.isRegularFile(file) ? Files.readString(file) : "";
        List<String> lines = existing.lines().map(String::strip).toList();
        if (lines.contains(entry) || lines.contains("[prefix]" + entry)) {
            return false;
        }
        String separator = existing.isEmpty() || existing.endsWith("\n") ? "" : System.lineSeparator();
        Files.writeString(file, separator + entry + System.lineSeparator(),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return true;
    }

    private static void createJunction(Path link, Path target) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset()).strip();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("mklink /J timed out");
        }
        if (process.exitValue() != 0 || !Files.isDirectory(link)) {
            throw new IOException("Could not create a junction at " + link + ": " + output);
        }
    }
}
