package com.asdrucorp.intellip.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RecentFoldersTest {

    @TempDir
    Path temp;

    @Test
    void mostRecentFirstWithoutDuplicates() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path b = Files.createDirectories(temp.resolve("b"));
        RecentFolders recent = new RecentFolders(temp.resolve("state/recent-folders.json"));

        recent.opened(a);
        recent.opened(b);
        recent.opened(a);

        assertThat(recent.list()).containsExactly(a, b);
        assertThat(new RecentFolders(temp.resolve("state/recent-folders.json")).list()).containsExactly(a, b);
    }

    @Test
    void foldersThatNoLongerExistAreSkipped() throws IOException {
        Path gone = Files.createDirectories(temp.resolve("gone"));
        Path kept = Files.createDirectories(temp.resolve("kept"));
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));
        recent.opened(kept);
        recent.opened(gone);

        Files.delete(gone);

        assertThat(recent.list()).containsExactly(kept);
    }

    @Test
    void keepsAtMostTheLimit() throws IOException {
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));
        for (int i = 0; i < RecentFolders.MAX + 3; i++) {
            recent.opened(Files.createDirectories(temp.resolve("p" + i)));
        }

        assertThat(recent.list()).hasSize(RecentFolders.MAX).first().isEqualTo(temp.resolve("p" + (RecentFolders.MAX + 2)));
    }

    @Test
    void missingOrBrokenFileMeansNoRecentFolders() throws IOException {
        assertThat(new RecentFolders(temp.resolve("none.json")).list()).isEmpty();
        Path broken = Files.writeString(temp.resolve("broken.json"), "{not json");
        assertThat(new RecentFolders(broken).list()).isEmpty();
    }
}
