package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.DataPackScanner;
import com.asdrucorp.intellip.project.FileWatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Keeps the list of the open project's data pack files current, so completion can suggest the project's own
 * functions, advancements, loot tables, predicates, tags and so on. Scans run off the UI thread and are repeated when
 * a file below a pack's {@code data/} folder is created, deleted or renamed, in the IDE or anywhere else. Only names
 * matter, so edits to a file's contents do not rescan.
 *
 * <p>Results go to the listener on the UI thread, and only when the list changed.
 */
@Component
public class DataPackIndexer implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DataPackIndexer.class);

    private final DataPackScanner scanner;
    private final FileWatcher.Factory watchers;
    private final UiExecutor ui;
    private final Debouncer scans;

    private volatile Consumer<List<String>> listener = files -> { };
    private volatile Path root;
    /** Touched only by scans, which the debouncer runs one at a time. */
    private FileWatcher watcher;
    private Path watchedRoot;
    /** The files last sent to the listener for {@link #watchedRoot}; null when nothing was sent yet. */
    private List<String> published;

    @Autowired
    public DataPackIndexer(DataPackScanner scanner, FileWatcher.Factory watchers, UiExecutor ui) {
        this(scanner, watchers, ui, Debouncer.delayed(Duration.ofMillis(300), "data-pack-index"));
    }

    DataPackIndexer(DataPackScanner scanner, FileWatcher.Factory watchers, UiExecutor ui, Debouncer scans) {
        this.scanner = scanner;
        this.watchers = watchers;
        this.ui = ui;
        this.scans = scans;
    }

    /** Receives the files below the project's {@code data/} folders (see {@link DataPackScanner.Result#files}). */
    public void setListener(Consumer<List<String>> listener) {
        this.listener = listener;
    }

    /** Indexes the project in {@code folder} and follows its changes. */
    public void open(Path folder) {
        root = folder.toAbsolutePath().normalize();
        refresh();
    }

    /** Scans the open project again, for example after a change the watcher cannot see. */
    public void refresh() {
        scans.submit(this::scan);
    }

    private void scan() {
        Path current = root;
        if (current == null) {
            return;
        }
        DataPackScanner.Result result;
        try {
            result = scanner.scan(current);
        } catch (IOException e) {
            log.warn("Cannot index the data packs in {}", current, e);
            result = new DataPackScanner.Result(List.of(), Set.of(current));
        }
        if (!current.equals(root)) {
            return;
        }
        follow(current, result.directories());
        List<String> files = result.files();
        if (files.equals(published)) {
            return;
        }
        published = files;
        Consumer<List<String>> target = listener;
        ui.execute(() -> {
            if (current.equals(root)) {
                target.accept(files);
            }
        });
    }

    private void follow(Path current, Set<Path> directories) {
        if (!current.equals(watchedRoot)) {
            closeWatcher();
            watchedRoot = current;
            published = null;
            try {
                watcher = watchers.start(current, changed -> refresh());
            } catch (IOException e) {
                log.warn("Cannot watch {}: new data pack files will show after the next save", current, e);
            }
        }
        if (watcher != null) {
            directories.forEach(watcher::watch);
        }
    }

    private void closeWatcher() {
        if (watcher != null) {
            watcher.close();
            watcher = null;
        }
    }

    @Override
    public void close() {
        scans.submit(this::closeWatcher);
    }
}
