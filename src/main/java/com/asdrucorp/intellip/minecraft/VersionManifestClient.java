package com.asdrucorp.intellip.minecraft;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/** Talks to Mojang's public launcher metadata (piston-meta) to resolve versions and download server jars. */
@Component
public class VersionManifestClient {

    static final URI MANIFEST = URI.create("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");

    /** What the IDE needs to know about one game version. */
    public record VersionInfo(String id, URI serverJar, String serverSha1, long serverSize, int javaMajorVersion) {
    }

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** Resolves {@code latest-release}, {@code latest-snapshot} or an explicit version id. */
    public VersionInfo resolve(String requested) throws IOException, InterruptedException {
        JsonObject manifest = getJson(MANIFEST);
        String id = switch (requested) {
            case "latest-release", "release" -> manifest.getAsJsonObject("latest").get("release").getAsString();
            case "latest-snapshot", "snapshot" -> manifest.getAsJsonObject("latest").get("snapshot").getAsString();
            default -> requested;
        };
        for (JsonElement element : manifest.getAsJsonArray("versions")) {
            JsonObject version = element.getAsJsonObject();
            if (version.get("id").getAsString().equals(id)) {
                return readVersion(id, getJson(URI.create(version.get("url").getAsString())));
            }
        }
        throw new IOException("Unknown Minecraft version '" + id + "'");
    }

    private static VersionInfo readVersion(String id, JsonObject json) throws IOException {
        JsonObject downloads = json.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("server")) {
            throw new IOException("Version " + id + " has no server jar download");
        }
        JsonObject server = downloads.getAsJsonObject("server");
        int java = json.has("javaVersion") ? json.getAsJsonObject("javaVersion").get("majorVersion").getAsInt() : 8;
        return new VersionInfo(id, URI.create(server.get("url").getAsString()), server.get("sha1").getAsString(),
                server.get("size").getAsLong(), java);
    }

    /** Downloads the server jar to {@code target}, verifying its sha1. */
    public void downloadServerJar(VersionInfo version, Path target) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        HttpResponse<InputStream> response = http.send(request(version.serverJar()), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("Server jar download failed: HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            Files.copy(body, partial, StandardCopyOption.REPLACE_EXISTING);
        }
        String actual = sha1(partial);
        if (!actual.equalsIgnoreCase(version.serverSha1())) {
            Files.deleteIfExists(partial);
            throw new IOException("Server jar checksum mismatch (expected " + version.serverSha1() + ", got " + actual + ")");
        }
        Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private JsonObject getJson(URI uri) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(uri), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("GET " + uri + " failed: HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static HttpRequest request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).header("User-Agent", "intelliP").GET().build();
    }

    static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
