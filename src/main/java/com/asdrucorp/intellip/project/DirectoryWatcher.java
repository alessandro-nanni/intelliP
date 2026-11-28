package com.asdrucorp.intellip.project;

import com.sun.nio.file.ExtendedWatchEventModifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * {@link FileWatcher} on top of {@link WatchService}.
 *
 * <p>On Windows the whole tree is watched with one recursive registration on the root
 * ({@code FILE_TREE}). Registering every folder separately would hold an open handle on each one, and Windows
 * refuses to rename or delete a folder while a handle is open on a folder inside it. Elsewhere each watched
 * folder gets its own registration (inotify and kqueue do not block renames).
 */
public final class DirectoryWatcher implements FileWatcher {

    private static final Logger log = LoggerFactory.getLogger(DirectoryWatcher.class);
    private static final WatchEvent.Kind<?>[] KINDS = {StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE};
    /** Events closer together than this are reported as one batch. */
    private static final long QUIET_MILLIS = 120;
    /** A steady stream of events (a build, a git checkout) is still reported this often. */
    private static final long MAX_BATCH_MILLIS = 1000;

    private final WatchService service;
    private final Consumer<Set<Path>> listener;
    private final Map<WatchKey, Path> keys = new ConcurrentHashMap<>();
    private final Set<Path> watched = ConcurrentHashMap.newKeySet();
    private final boolean recursive;
    private volatile boolean closed;

    private DirectoryWatcher(Path root, Consumer<Set<Path>> listener) throws IOException {
        this.service = root.getFileSystem().newWatchService();
        this.listener = listener;
        this.recursive = registerTree(root);
        Thread.ofPlatform().name("file-watcher").daemon(true).start(this::run);
    }

    /** A {@link FileWatcher.Factory}. */
    public static FileWatcher start(Path root, Consumer<Set<Path>> changedDirectories) throws IOException {
        return new DirectoryWatcher(root.toAbsolutePath().normalize(), changedDirectories);
    }

    private boolean registerTree(Path root) {
        try {
            keys.put(root.register(service, KINDS, ExtendedWatchEventModifier.FILE_TREE), root);
            return true;
        } catch (UnsupportedOperationException | IOException e) {
            return false;
        }
    }

    @Override
    public void watch(Path directory) {
        Path dir = directory.toAbsolutePath().normalize();
        if (!watched.add(dir) || recursive || closed) {
            return;
        }
        try {
            keys.put(dir.register(service, KINDS), dir);
        } catch (IOException | ClosedWatchServiceException e) {
            watched.remove(dir);
            log.debug("Cannot watch {}: {}", dir, e.toString());
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            service.close();
        } catch (IOException e) {
            log.debug("Closing the watch service failed", e);
        }
    }

    private void run() {
        try {
            while (!closed) {
                Set<Path> changed = new HashSet<>();
                collect(service.take(), changed);
                long deadline = System.currentTimeMillis() + MAX_BATCH_MILLIS;
                WatchKey next;
                while (System.currentTimeMillis() < deadline
                        && (next = service.poll(QUIET_MILLIS, TimeUnit.MILLISECONDS)) != null) {
                    collect(next, changed);
                }
                if (!changed.isEmpty() && !closed) {
                    try {
                        listener.accept(Set.copyOf(changed));
                    } catch (RuntimeException e) {
                        log.warn("File change listener failed", e);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ClosedWatchServiceException e) {
            // closed: the thread ends
        }
    }

    private void collect(WatchKey key, Set<Path> changed) {
        Path base = keys.get(key);
        for (WatchEvent<?> event : key.pollEvents()) {
            if (event.kind() == StandardWatchEventKinds.OVERFLOW || base == null) {
                changed.addAll(watched);
                continue;
            }
            Path parent = base.resolve((Path) event.context()).getParent();
            if (parent != null && watched.contains(parent)) {
                changed.add(parent);
            }
        }
        if (!key.reset()) {
            // The folder is gone. Its parent reports the deletion; forget it so a new folder with the same
            // name can be registered again.
            keys.remove(key);
            if (base != null && !recursive) {
                watched.remove(base);
            }
        }
    }
}
