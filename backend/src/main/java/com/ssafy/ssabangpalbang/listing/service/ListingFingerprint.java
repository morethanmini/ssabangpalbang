package com.ssafy.ssabangpalbang.listing.service;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

final class ListingFingerprint {
    private static final JsonMapper CANONICAL=JsonMapper.builder().addModule(new JavaTimeModule()).enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private ListingFingerprint() {}
    static String of(Object value) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CANONICAL.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e) {throw new IllegalStateException("Listing fingerprint failed",e);}
    }
}
