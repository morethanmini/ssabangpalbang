package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.server.PathContainer;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 관리자 아파트·실거래 컨트롤러의 모든 매핑 경로가 BE-071 {@link AdminPermission#APARTMENT} 경로 묶음
 * ({@code /api/v1/admin/apartment/**}) 안에 있다. 밖으로 나간 경로는 관리자 보안 체인의 denyAll에 걸려 403이 되거나
 * 다른 권한 묶음에 들어가므로, 컨트롤러를 추가·수정할 때 여기서 잡는다.
 */
class AdminApartmentPathsTest {

    private static final String ADMIN_CONTROLLER_PACKAGE = "com.ssafy.ssabangpalbang.apartment.admin";

    @Test
    void 경로_접두는_APARTMENT_권한_경로_묶음과_같다() {
        assertThat(AdminPermission.APARTMENT.pathPattern()).isEqualTo(AdminApartmentPaths.BASE + "/**");
    }

    @Test
    void 관리자_컨트롤러의_모든_경로가_APARTMENT_권한_경로_묶음_안에_있다() {
        Set<String> paths = adminControllerPaths();

        // 스캔이 실제로 동작하는지(223·238·207·226·이관 대표 경로)
        assertThat(paths).contains(
                "/api/v1/admin/apartment/apartments",
                "/api/v1/admin/apartment/apartments/{apartmentId}",
                "/api/v1/admin/apartment/apartments/merge",
                "/api/v1/admin/apartment/apartments/{manualApartmentId}/transfer/preview",
                "/api/v1/admin/apartment/apartments/{manualApartmentId}/transfer",
                "/api/v1/admin/apartment/transaction-gaps/groups",
                "/api/v1/admin/apartment/transaction-sources",
                "/api/v1/admin/apartment/transactions/recollect",
                "/api/v1/admin/apartment/match-rules/{ruleId}/delete-preview",
                "/api/v1/admin/apartment/exclusions/{exclusionId}",
                "/api/v1/admin/apartment/transaction-links/review",
                "/api/v1/admin/apartment/relinks/{historyId}/retry"
        );
        PathPattern apartmentPattern = PathPatternParser.defaultInstance.parse(AdminPermission.APARTMENT.pathPattern());
        List<String> outside = paths.stream()
                // {변수}는 임의 값 한 칸으로 바꿔 실제 요청 경로처럼 맞춘다.
                .filter(path -> !apartmentPattern.matches(PathContainer.parsePath(path.replaceAll("\\{[^}]+}", "1"))))
                .toList();
        assertThat(outside).isEmpty();
    }

    private static Set<String> adminControllerPaths() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> paths = new TreeSet<>();
        for (BeanDefinition definition : scanner.findCandidateComponents(ADMIN_CONTROLLER_PACKAGE)) {
            Class<?> type = ClassUtils.resolveClassName(definition.getBeanClassName(), null);
            List<String> prefixes = mappingPaths(AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class));
            for (Method method : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                for (String prefix : prefixes) {
                    for (String suffix : mappingPaths(mapping)) {
                        paths.add(prefix + suffix);
                    }
                }
            }
        }
        return paths;
    }

    private static List<String> mappingPaths(RequestMapping mapping) {
        List<String> paths = new ArrayList<>();
        if (mapping == null || mapping.path().length == 0) {
            paths.add("");
            return paths;
        }
        paths.addAll(List.of(mapping.path()));
        return paths;
    }
}
