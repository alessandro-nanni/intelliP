package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.CommandGrammar;
import com.asdrucorp.intellip.language.CommandTreeLoader;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.language.McFunctionLanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Owns the active command grammar. It starts with the bundled fallback, then (if enabled) replaces it with
 * the grammar generated from the real Minecraft server jar, publishing {@link MinecraftDataChangedEvent}.
 *
 * <p>Cache layout: {@code <cacheDir>/<version>/server.jar}, {@code <cacheDir>/<version>/generated/reports/*.json}.
 */
@Service
public class MinecraftDataService implements LanguageSupportProvider {

    private static final Logger log = LoggerFactory.getLogger(MinecraftDataService.class);
    private static final String FALLBACK = "/minecraft/fallback/";

    private final IntelliPProperties.Minecraft config;
    private final VersionManifestClient manifest;
    private final DataGeneratorRunner generator;
    private final ApplicationEventPublisher events;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform()
            .name("minecraft-data").daemon(true).factory());

    private volatile LanguageSupport current;

    public MinecraftDataService(IntelliPProperties properties, VersionManifestClient manifest,
                                DataGeneratorRunner generator, ApplicationEventPublisher events) {
        this.config = properties.minecraft();
        this.manifest = manifest;
        this.generator = generator;
        this.events = events;
        this.current = loadBundled();
    }

    /** The grammar in use right now. Never null. */
    @Override
    public LanguageSupport languageSupport() {
        return current;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (config.autoGenerate()) {
            worker.submit(this::generateAndLoad);
        } else {
            status("Using bundled grammar (data generation disabled)", false);
        }
    }

    private void generateAndLoad() {
        try {
            Path reports = obtainReports();
            String version = reports.getParent().getParent().getFileName().toString();
            LanguageSupport generated = load(readJson(reports.resolve("commands.json")),
                    readJson(reports.resolve("registries.json")), "Minecraft " + version);
            current = generated;
            events.publishEvent(new MinecraftDataChangedEvent(generated));
            status("Loaded command grammar for Minecraft " + version, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Could not generate Minecraft data, staying on the bundled grammar", e);
            status("Using bundled grammar: " + e.getMessage(), false);
        }
    }

    /** Returns the {@code reports} directory for the configured version, generating it if needed. */
    private Path obtainReports() throws IOException, InterruptedException {
        Path cacheDir = config.resolvedCacheDir();
        VersionManifestClient.VersionInfo version;
        try {
            status("Resolving Minecraft version '" + config.version() + "'…", true);
            version = manifest.resolve(config.version());
        } catch (IOException e) {
            Optional<Path> cached = newestCachedReports(cacheDir);
            if (cached.isPresent()) {
                log.info("Offline ({}), using cached reports {}", e.getMessage(), cached.get());
                return cached.get();
            }
            throw e;
        }

        Path versionDir = cacheDir.resolve(version.id());
        Path reports = versionDir.resolve("generated").resolve("reports");
        if (Files.isRegularFile(reports.resolve("commands.json"))) {
            return reports;
        }
        if (generator.javaFeatureVersion() < version.javaMajorVersion()) {
            throw new IOException("Minecraft " + version.id() + " needs Java " + version.javaMajorVersion()
                    + ", set intellip.minecraft.java-executable");
        }
        Path serverJar = versionDir.resolve("server.jar");
        if (!Files.isRegularFile(serverJar)) {
            status("Downloading Minecraft " + version.id() + " server.jar (" + version.serverSize() / (1024 * 1024) + " MB)…", true);
            manifest.downloadServerJar(version, serverJar);
        }
        status("Running the Minecraft " + version.id() + " data generator…", true);
        generator.generateReports(serverJar, versionDir.resolve("generated"), versionDir.resolve("work"));
        if (!Files.isRegularFile(reports.resolve("commands.json"))) {
            throw new IOException("Data generator produced no commands.json");
        }
        return reports;
    }

    private static Optional<Path> newestCachedReports(Path cacheDir) throws IOException {
        if (!Files.isDirectory(cacheDir)) {
            return Optional.empty();
        }
        try (Stream<Path> versions = Files.list(cacheDir)) {
            return versions.map(dir -> dir.resolve("generated").resolve("reports"))
                    .filter(dir -> Files.isRegularFile(dir.resolve("commands.json")))
                    .max(Comparator.comparing(MinecraftDataService::lastModified));
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path.resolve("commands.json")).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static LanguageSupport loadBundled() {
        return load(readResource(FALLBACK + "commands.json"), readResource(FALLBACK + "registries.json"),
                "bundled fallback grammar");
    }

    static LanguageSupport load(JsonObject commands, JsonObject registries, String description) {
        RegistryData registryData = RegistryData.fromReport(registries);
        CommandGrammar grammar = new CommandTreeLoader(new ArgumentTypeFactory(registryData)).load(commands, description);
        return new McFunctionLanguageSupport(grammar);
    }

    private static JsonObject readJson(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject readResource(String path) {
        try (InputStream in = MinecraftDataService.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled resource " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void status(String message, boolean busy) {
        log.info(message);
        events.publishEvent(new MinecraftDataStatusEvent(message, busy));
    }
}
