package com.asdrucorp.intellip.project;

import com.google.gson.Gson;

/**
 * Writes {@code pack.mcmeta}. Formats that support it get {@code min_format}/{@code max_format}
 * ({@code [major, minor]}); older formats get the classic {@code pack_format} integer.
 */
public final class PackMcmeta {

    private static final Gson GSON = new Gson();

    /** {@code %1$d} major, {@code %2$d} minor, {@code %3$s} description as a JSON string. */
    private static final String MIN_MAX_FORMAT = """
            {
              "pack": {
                "min_format": [%1$d, %2$d],
                "max_format": [%1$d, %2$d],
                "description": [%3$s]
              }
            }
            """;

    /** {@code %1$d} pack format, {@code %2$s} description as a JSON string. */
    private static final String PACK_FORMAT = """
            {
              "pack": {
                "pack_format": %1$d,
                "description": [%2$s]
              }
            }
            """;

    private PackMcmeta() {
    }

    public static String dataPack(PackFormats formats, String description) {
        return render(formats.data(), PackFormats.DATA_MIN_MAX_FORMAT_SINCE, description);
    }

    public static String resourcePack(PackFormats formats, String description) {
        return render(formats.resource(), PackFormats.RESOURCE_MIN_MAX_FORMAT_SINCE, description);
    }

    static String render(PackVersion format, int minMaxSince, String description) {
        String jsonDescription = GSON.toJson(description);
        return format.major() >= minMaxSince
                ? MIN_MAX_FORMAT.formatted(format.major(), format.minor(), jsonDescription)
                : PACK_FORMAT.formatted(format.major(), jsonDescription);
    }
}
