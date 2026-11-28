package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Creates real links in a temporary folder: a symbolic link, or a junction on Windows without the privilege. */
class ProjectServiceTest {

    @TempDir
    Path temp;

    private final ProjectService service = new ProjectService(new ProjectGenerator(),
            new GitInitializer("intellip-no-such-git"), new PackLinker());

    @Test
    void linksBothPacksAndAllowsTheDataPackTarget() throws Exception {
        Path gameDir = temp.resolve(".minecraft");
        Path world = Files.createDirectories(gameDir.resolve("saves/Test"));
        Files.createFile(world.resolve("level.dat"));
        Path root = temp.resolve("repo/Graph Thing");

        CreatedProject created = service.create(new ProjectSpec(root, "Graph Thing", "graph", "Graph thing", "26.3",
                ProjectGeneratorTest.MODERN, true, false, world));

        assertThat(created.warnings()).isEmpty();
        assertThat(created.notes()).hasSize(2);
        assertThat(world.resolve("datapacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(gameDir.resolve("resourcepacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(Files.readAllLines(gameDir.resolve("allowed_symlinks.txt")))
                .containsExactly(root.resolve("datapack").toAbsolutePath().normalize().toString());

        // Edits in the project are what the game sees.
        Files.writeString(root.resolve("datapack/data/graph/function/tick.mcfunction"), """
                say hi
                """);
        assertThat(world.resolve("datapacks/Graph Thing/data/graph/function/tick.mcfunction")).hasContent("say hi");
    }

    @Test
    void missingGitIsAWarningNotAFailure() throws Exception {
        Path root = temp.resolve("with-git");
        CreatedProject created = service.create(new ProjectSpec(root, "with-git", "graph", "x", "26.3",
                ProjectGeneratorTest.MODERN, false, true, null));

        assertThat(created.mainFunction()).isRegularFile();
        assertThat(created.warnings()).singleElement().asString().startsWith("Git:");
    }

    @Test
    void existingLinkIsReportedAndOtherStepsStillRun() throws Exception {
        Path gameDir = temp.resolve("game");
        Path world = Files.createDirectories(gameDir.resolve("saves/W"));
        Files.createFile(world.resolve("level.dat"));
        Files.createDirectories(world.resolve("datapacks/p"));

        CreatedProject created = service.create(new ProjectSpec(temp.resolve("p"), "p", "p", "x", "26.3",
                ProjectGeneratorTest.MODERN, true, false, world));

        assertThat(created.warnings()).singleElement().asString().startsWith("Data pack link:");
        assertThat(gameDir.resolve("resourcepacks/p/pack.mcmeta")).isRegularFile();
    }

    @Test
    void allowListIsAppendedOnceAndKeepsExistingEntries() throws IOException {
        Path gameDir = Files.createDirectories(temp.resolve("game"));
        Files.writeString(gameDir.resolve("allowed_symlinks.txt"), "D:/elsewhere/datapack");
        PackLinker linker = new PackLinker();
        Path target = temp.resolve("repo/datapack");

        assertThat(linker.allowSymlinkTarget(gameDir, target)).isTrue();
        assertThat(linker.allowSymlinkTarget(gameDir, target)).isFalse();
        assertThat(Files.readAllLines(gameDir.resolve("allowed_symlinks.txt")))
                .containsExactly("D:/elsewhere/datapack", target.toAbsolutePath().normalize().toString());
    }

    @Test
    void linkRefusesToReplaceAnything() throws IOException {
        Path existing = Files.createDirectories(temp.resolve("existing"));
        assertThatThrownBy(() -> new PackLinker().link(existing, temp))
                .isInstanceOf(FileAlreadyExistsException.class);
    }
}
