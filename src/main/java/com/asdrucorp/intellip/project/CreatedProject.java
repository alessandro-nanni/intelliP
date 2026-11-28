package com.asdrucorp.intellip.project;

import java.nio.file.Path;
import java.util.List;

/**
 * The outcome of creating a project.
 *
 * @param mainFunction the file to open first ({@code load.mcfunction})
 * @param notes        what happened besides writing files, e.g. "Linked the data pack into world 'Test'"
 * @param warnings     optional steps that failed (git, links); the project itself was created
 */
public record CreatedProject(String name, Path root, Path mainFunction, List<String> notes, List<String> warnings) {

    public CreatedProject {
        notes = List.copyOf(notes);
        warnings = List.copyOf(warnings);
    }
}
