package com.ssafy.ssabangpalbang.apartment.catalog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Reviewed K-apt identifiers. Never infer an exclusion from the name or a missing image. */
public final class KaptCatalogExclusions {
    private static final Set<String> CODES = load();

    private KaptCatalogExclusions() {}

    public static Set<String> codes() {
        return CODES;
    }

    public static boolean contains(String code) {
        return code != null && CODES.contains(code.trim());
    }

    private static Set<String> load() {
        Set<String> codes = new HashSet<>();
        append(codes, "/catalog/kapt-exclusions-20260805.txt", 507);
        append(codes, "/catalog/kapt-exclusions-20261114.txt", 15);
        // Keep the original audit lists intact. Restore only Brighton Yeouido, not similarly named complexes.
        if (!codes.remove("A10022891")) {
            throw new IllegalStateException("Restored Brighton Yeouido code missing from the historical exclusions");
        }
        return Set.copyOf(codes);
    }

    private static void append(Set<String> codes, String resource, int expected) {
        int initialSize = codes.size();
        var stream = Objects.requireNonNull(KaptCatalogExclusions.class.getResourceAsStream(resource), resource);
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.US_ASCII))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.matches("A[0-9]+") || !codes.add(line)) {
                    throw new IllegalStateException("Invalid or duplicate K-apt code in " + resource + ": " + line);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable K-apt exclusions: " + resource, e);
        }
        if (codes.size() - initialSize != expected) throw new IllegalStateException("Incomplete exclusions: " + resource);
    }
}
