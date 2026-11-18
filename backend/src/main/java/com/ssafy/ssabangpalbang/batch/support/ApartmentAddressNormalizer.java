package com.ssafy.ssabangpalbang.batch.support;

/**
 * 좌표 재조회 여부를 판단하려고 주소를 비교 가능한 형태로 바꾼다. 저장값을 바꾸는 용도가 아니다.
 * 괄호 참고항목(예: "(역삼동, 래미안)")과 공백 차이는 같은 주소로 본다.
 */
public final class ApartmentAddressNormalizer {

    private ApartmentAddressNormalizer() {
    }

    public static String normalize(String address) {
        if (address == null) {
            return null;
        }
        String normalized = address
                .replaceAll("\\([^()]*\\)", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return normalized.isEmpty() ? null : normalized;
    }

    /** 새 주소가 없으면(null) 기존 주소를 유지하므로 바뀌지 않은 것으로 본다. */
    public static boolean changed(String existingAddress, String newAddress) {
        String next = normalize(newAddress);
        if (next == null) {
            return false;
        }
        return !next.equals(normalize(existingAddress));
    }
}
