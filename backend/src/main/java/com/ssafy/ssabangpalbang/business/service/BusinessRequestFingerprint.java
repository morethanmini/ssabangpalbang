package com.ssafy.ssabangpalbang.business.service;

import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class BusinessRequestFingerprint {
    private BusinessRequestFingerprint() {}

    static String of(BusinessDetails details) {
        // Length-prefix each normalized field, so separators inside user input cannot create collisions.
        StringBuilder canonical = new StringBuilder();
        for (String value : new String[]{details.businessType().name(), details.businessName(),
                details.businessRegistrationNumber(), details.contactName(), details.contactPhone(), details.contactEmail()}) {
            canonical.append(value == null ? "-1:" : value.length() + ":" + value);
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
