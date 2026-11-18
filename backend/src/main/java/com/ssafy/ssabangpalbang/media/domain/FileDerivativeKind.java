package com.ssafy.ssabangpalbang.media.domain;

/**
 * file_derivative.derivative_kind 값이다. BE-009 공개용 사본 종류.
 */
public enum FileDerivativeKind {
    /** 얼굴·번호판 등을 가리고 EXIF를 제거한 공개용 사본. */
    PUBLIC_REDACTED,
    /** 공개용 사본에서 만든 축소 이미지. */
    THUMBNAIL
}
