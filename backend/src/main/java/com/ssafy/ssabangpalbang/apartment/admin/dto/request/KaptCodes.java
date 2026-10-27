package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

/** K-apt 단지코드 입력 형식. 수동 단지 접두사({@code MANUAL-})는 받지 않는다(V69 CHECK와 같다). */
public final class KaptCodes {

    public static final String PATTERN = "^(?!MANUAL-)[A-Za-z0-9-]{1,50}$";
    public static final String MESSAGE = "K-apt 단지코드는 영문·숫자·하이픈 50자 이하이고 MANUAL-로 시작할 수 없습니다.";

    private KaptCodes() {
    }
}
