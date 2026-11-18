package com.ssafy.ssabangpalbang.residenceevidence.gateway;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 거주 증빙 저장소 포트(INF-007/221). 백엔드는 원본 바이트를 읽거나 쓰지 않고 키·서명 URL만 다룬다.
 *
 * <p>계약 위반·장애는 모두 {@code RESIDENCE_EVIDENCE_UNAVAILABLE}로 실패한다. 대체 동작으로 성공 처리하지 않는다.
 * 아래 레코드의 {@code toString()}은 URL·키·헤더 값을 가린다(로그·예외 메시지 유출 방지).
 */
public interface ResidenceEvidenceStorage {

    /** 회원 앱이 원본을 직접 PUT할 서명 URL을 받는다. */
    PreparedUpload prepareUpload(String contentType, long sizeBytes);

    /** 업로드된 객체를 확인하고 업로드 키와 다른 불변 최종 키를 받는다. 같은 업로드 키로 다시 불러도 결과가 같다. */
    StoredObject verify(String uploadKey, String contentType, long sizeBytes);

    /** 관리자 열람용 서명 GET URL. 만료는 설정 상한(최대 5분) 안이어야 한다. */
    ViewUrl viewUrl(String objectKey);

    /** 이름이 지정된 객체를 지운다. 이미 없으면(404) 정상으로 본다. */
    void delete(String key);

    record PreparedUpload(
            String uploadKey,
            String uploadUrl,
            String method,
            Map<String, String> requiredHeaders,
            Instant expiresAt
    ) {

        public PreparedUpload {
            Objects.requireNonNull(uploadKey);
            Objects.requireNonNull(uploadUrl);
            Objects.requireNonNull(method);
            Objects.requireNonNull(expiresAt);
            requiredHeaders = Map.copyOf(requiredHeaders);
        }

        @Override
        public String toString() {
            return "PreparedUpload[redacted, expiresAt=" + expiresAt + "]";
        }
    }

    record StoredObject(String key, String contentType, long sizeBytes, String etag) {

        public StoredObject {
            Objects.requireNonNull(key);
        }

        @Override
        public String toString() {
            return "StoredObject[redacted, contentType=" + contentType + ", sizeBytes=" + sizeBytes + "]";
        }
    }

    record ViewUrl(String url, Instant expiresAt) {

        public ViewUrl {
            Objects.requireNonNull(url);
            Objects.requireNonNull(expiresAt);
        }

        @Override
        public String toString() {
            return "ViewUrl[redacted, expiresAt=" + expiresAt + "]";
        }
    }
}
