package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.apartment.catalog.ReviewedApartmentImages;
import com.ssafy.ssabangpalbang.apartment.catalog.KaptCatalogExclusions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

@DataJpaTest(properties = "spring.datasource.url=jdbc:h2:mem:reviewed-images;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ReviewedApartmentImagesRepositoryTest {
    @Autowired ApartmentRepository repository;

    @Test
    @Sql(statements = {
            "CREATE TABLE apartment (id BIGINT PRIMARY KEY, complex_code VARCHAR(50) NOT NULL)",
            "CREATE TABLE apartment_image (apartment_id BIGINT PRIMARY KEY, object_key VARCHAR(240) NOT NULL)",
            "INSERT INTO apartment VALUES (91,'A10019837'),(812,'A10023488'),(50,'A10019905'),(64,'OTHER'),(6785,'A10022891'),(6786,'A10022897')",
            "INSERT INTO apartment_image VALUES (812,'apartment-images/v1/original.webp'),(64,'legacy.webp')"
    })
    void looksUpReviewedCodeNotDatabaseIdAndPreservesExistingArtAndFallback() {
        String bundled = ReviewedApartmentImages.PREFIX + "A10019837.webp";
        assertThat(repository.findImageObjectKeyByApartmentId(91L)).contains(bundled);
        assertThat(repository.existsByIdAndComplexCodeNotIn(6785L, KaptCatalogExclusions.codes())).isTrue();
        assertThat(repository.existsByIdAndComplexCodeNotIn(6786L, KaptCatalogExclusions.codes())).isFalse();
        assertThat(repository.findImageObjectKeyByApartmentId(6785L))
                .contains(ReviewedApartmentImages.PREFIX + "A10022891.webp");
        assertThat(repository.findImageObjectKeyByApartmentId(50L)).isEmpty();
        assertThat(repository.findImageObjectKeyByApartmentId(999L)).isEmpty();
        assertThat(repository.findImageObjectKeysByApartmentIds(List.of(91L,812L,50L,64L)))
                .extracting(ApartmentImageKeyRow::getApartmentId, ApartmentImageKeyRow::getObjectKey)
                .containsExactlyInAnyOrder(tuple(91L,bundled),tuple(812L,"apartment-images/v1/original.webp"),
                        tuple(64L,"legacy.webp"));
    }
}
