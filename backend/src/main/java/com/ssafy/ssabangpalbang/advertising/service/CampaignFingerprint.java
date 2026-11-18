package com.ssafy.ssabangpalbang.advertising.service;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class CampaignFingerprint {
    private static final JsonMapper MAPPER=JsonMapper.builder().addModule(new JavaTimeModule())
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private CampaignFingerprint() {}
    public static String of(Long businessId,CampaignDetails details) {
        try {
            var node=MAPPER.valueToTree(details);
            var sorted=MAPPER.createArrayNode();
            details.placements().stream().sorted().forEach(p -> sorted.add(p.name()));
            ((com.fasterxml.jackson.databind.node.ObjectNode)node).set("placements",sorted);
            String canonical=businessId+":"+MAPPER.writeValueAsString(node);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) { throw new IllegalStateException("Campaign fingerprint failed",exception); }
    }
}
