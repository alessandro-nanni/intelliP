package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Creates a project: files first, then the optional git repository and links into the test world. */
public final class ProjectService implements ProjectCreator {

    private final ProjectGenerator generator;
    private final GitInitializer git;
    private final PackLinker linker;

    public ProjectService(ProjectGenerator generator, GitInitializer git, PackLinker linker) {
        this.generator = generator;
        this.git = git;
        this.linker = linker;
    }

    @Override
    public CreatedProject create(ProjectSpec spec) throws IOException, InterruptedException {
        Path mainFunction = generator.generate(spec);
        List<String> notes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (spec.git()) {
            try {
                git.init(spec.root());
                notes.add("initialized a Git repository");
            } catch (IOException e) {
                warnings.add("Git: " + e.getMessage());
            }
        }
        Optional<Path> world = spec.world();
        if (world.isPresent()) {
            link(spec, world.get(), notes, warnings);
        }
        return new CreatedProject(spec.name(), spec.root(), mainFunction, notes, warnings);
    }

    private void link(ProjectSpec spec, Path world, List<String> notes, List<String> warnings)
            throws InterruptedException {
        Optional<Path> gameDirectory = MinecraftWorlds.gameDirectoryOf(world);
        List<PackLinker.Link> links = new ArrayList<>();
        links.add(new PackLinker.Link(MinecraftWorlds.datapacksDirectory(world).resolve(spec.name()), spec.datapackDir()));
        Optional<Path> resourcepacks = MinecraftWorlds.resourcepacksDirectory(world);
        if (spec.resourcePack()) {
            if (resourcepacks.isPresent()) {
                links.add(new PackLinker.Link(resourcepacks.get().resolve(spec.name()), spec.resourcepackDir()));
            } else {
                warnings.add("Resource pack link: " + world
                        + " is not inside a saves folder, so the resourcepacks folder is unknown");
            }
        }

        PackLinker.Method method;
        try {
            method = linker.link(links);
        } catch (IOException e) {
            warnings.add("Links: " + e.getMessage());
            return;
        }
        notes.add("linked the data pack into world '" + world.getFileName() + "' (" + method + ")");
        if (links.size() > 1) {
            notes.add("linked the resource pack into " + resourcepacks.orElseThrow());
        }
        if (gameDirectory.isEmpty()) {
            return;
        }
        try {
            for (PackLinker.Link link : links) {
                linker.allowSymlinkTarget(gameDirectory.get(), link.target());
            }
        } catch (IOException e) {
            warnings.add("allowed_symlinks.txt: " + e.getMessage());
        }
    }
}
