package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolIndex;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Keeps the index of the objectives, tags, storages and macro parameters the open project's functions name
 * ({@link SymbolIndex}), and the text components of its JSON files. Files are read off the UI thread, and read again only when their size or modification
 * time changed; the text of open tabs wins over the disk, so the index follows typing. Work is debounced and done one
 * pass at a time.
 *
 * <p>The listener gets the {@linkplain SymbolIndex#summary() summary} on the UI thread, and only when it changed;
 * {@link #index()} answers go to definition and find usages.
 */
@Component
public class SymbolIndexer {

    private static final Logger log = LoggerFactory.getLogger(SymbolIndexer.class);
    private static final String FUNCTION_EXTENSION = ".mcfunction";
    /** JSON files name objectives and storages too, in their text components. */
    private static final String JSON_EXTENSION = ".json";
    /** Larger files are not indexed, as the editor does not open them either. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** What a file was when it was last read. */
    private record Stamp(long size, long modified) {
    }

    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final Debouncer passes;
    /** The text of each open tab, by file: indexed instead of the disk. */
    private final Map<Path, String> open = new ConcurrentHashMap<>();

    /** The active version's language once it changed; until then {@link #languages}' (read when a pass runs). */
    private volatile LanguageSupport language;
    private volatile List<Path> packs = List.of();
    private volatile List<String> files = List.of();
    private volatile Consumer<ProjectSymbols> listener = symbols -> { };
    private volatile SymbolIndex index = SymbolIndex.EMPTY;
    /** Touched only by passes, which the debouncer runs one at a time. */
    private final Map<Path, Stamp> stamps = new HashMap<>();
    private ProjectSymbols published;

    @Autowired
    public SymbolIndexer(LanguageSupportProvider languages, UiExecutor ui) {
        this(languages, ui, Debouncer.delayed(Duration.ofMillis(300), "symbol-index"));
    }

    SymbolIndexer(LanguageSupportProvider languages, UiExecutor ui, Debouncer passes) {
        this.languages = languages;
        this.ui = ui;
        this.passes = passes;
    }

    /** Receives the project's symbols whenever they change, on the UI thread. */
    public void setListener(Consumer<ProjectSymbols> listener) {
        this.listener = listener;
    }

    /** The index as of the last pass: where each symbol is mentioned. */
    public SymbolIndex index() {
        return index;
    }

    /**
     * The project's data packs were scanned: their folders and the files below their {@code data/} folders (relative to
     * it). Files that changed since they were last read are read again. Any thread.
     */
    public void projectScanned(List<Path> dataPacks, List<String> dataFiles) {
        packs = List.copyOf(dataPacks);
        files = List.copyOf(dataFiles);
        refresh();
    }

    /** The text of {@code file}'s tab changed, or its tab closed ({@code text} null): the disk counts again. */
    public void documentChanged(Path file, String text) {
        if (file == null || !file.getFileName().toString().endsWith(FUNCTION_EXTENSION)) {
            return;
        }
        Path normalized = file.toAbsolutePath().normalize();
        if (text == null) {
            open.remove(normalized);
        } else if (text.equals(open.put(normalized, text))) {
            return;
        }
        refresh();
    }

    /** Indexes again what changed. */
    public void refresh() {
        passes.submit(this::pass);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        language = event.languageSupport();
        passes.submit(() -> {
            // Another grammar reads commands differently: everything is read again.
            stamps.clear();
            index = SymbolIndex.EMPTY;
            pass();
        });
    }

    private void pass() {
        LanguageSupport support = language != null ? language : languages.languageSupport();
        Set<Path> functions = functionFiles();
        functions.addAll(open.keySet().stream().filter(file -> packs.stream()
                .anyMatch(pack -> file.startsWith(pack.toAbsolutePath().normalize().resolve("data")))).toList());
        SymbolIndex next = index.retain(functions::contains);
        stamps.keySet().retainAll(functions);
        for (Path file : functions) {
            String text = open.get(file);
            Stamp stamp = null;
            if (text == null) {
                stamp = stamp(file);
                if (stamp == null) {
                    next = next.without(file);
                    stamps.remove(file);
                    continue;
                }
                if (stamp.equals(stamps.get(file)) && next.contains(file)) {
                    continue;
                }
                text = read(file, stamp);
                if (text == null) {
                    next = next.without(file);
                    continue;
                }
            }
            try {
                LanguageSupport fileSupport = support.forFile(file.toString());
                next = next.with(file, SymbolIndex.occurrences(file, text, fileSupport.symbols(text)));
            } catch (RuntimeException e) {
                log.debug("Cannot index the symbols of {}", file, e);
                next = next.without(file);
            }
            if (stamp != null) {
                stamps.put(file, stamp);
            } else {
                // An open tab's text is not the disk's: read the file again once the tab closes.
                stamps.remove(file);
            }
        }
        index = next;
        ProjectSymbols summary = next.summary();
        if (summary.equals(published)) {
            return;
        }
        published = summary;
        Consumer<ProjectSymbols> target = listener;
        ui.execute(() -> target.accept(summary));
    }

    /** The function and JSON files of the project's data packs, as last scanned. */
    private Set<Path> functionFiles() {
        Set<Path> found = new LinkedHashSet<>();
        List<Path> currentPacks = packs;
        for (String file : files) {
            if (!file.endsWith(FUNCTION_EXTENSION) && !file.endsWith(JSON_EXTENSION)) {
                continue;
            }
            for (Path pack : currentPacks) {
                Path data = pack.toAbsolutePath().normalize().resolve("data");
                Path resolved = data.resolve(file).normalize();
                if (resolved.startsWith(data) && (open.containsKey(resolved) || Files.isRegularFile(resolved))) {
                    found.add(resolved);
                    break;
                }
            }
        }
        return found;
    }

    private static Stamp stamp(Path file) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            return attributes.isRegularFile() ? new Stamp(attributes.size(), attributes.lastModifiedTime().toMillis()) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String read(Path file, Stamp stamp) {
        if (stamp.size() > MAX_FILE_BYTES) {
            return null;
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            log.debug("Cannot read {} for the symbol index", file, e);
            return null;
        }
    }
}
