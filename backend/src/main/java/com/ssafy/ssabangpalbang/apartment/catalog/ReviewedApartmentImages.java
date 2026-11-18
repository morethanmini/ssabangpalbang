package com.ssafy.ssabangpalbang.apartment.catalog;

import java.util.Set;

/** Immutable, reviewed artwork shipped with the API; existing catalog artwork takes precedence. */
public final class ReviewedApartmentImages {
    private ReviewedApartmentImages() {}

    public static final String PREFIX = "api/v1/public/apartment-illustrations/20261114/";
    public static final String WEB_PATH = "/" + PREFIX + "*.webp";
    public static final Set<String> CODES = Set.of(
            "A10019837", "A10019854", "A10019860", "A10019865", "A10019871",
            "A10019883", "A10019899", "A10019911", "A10019919", "A10019921",
            "A10019938", "A10019943", "A10019957", "A10019964", "A10019966",
            "A10019967", "A10019968", "A10019979", "A10022891", "A10023488", "A10027909"
    );
}
