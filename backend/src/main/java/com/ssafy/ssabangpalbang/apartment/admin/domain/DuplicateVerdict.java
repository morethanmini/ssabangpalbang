package com.ssafy.ssabangpalbang.apartment.admin.domain;

/** 수동 등록 전 중복 확인 판정. */
public enum DuplicateVerdict {

    /** 기존 단지 후보도, K-apt 적재 실패 단지도 없다. */
    NO_CANDIDATE,
    /** 같은 단지로 보이는 기존 단지(K-apt·수동)가 있다. {@code confirmDistinct=true}일 때만 등록한다. */
    DUPLICATE_SUSPECTED,
    /** K-apt 목록에는 있는데 기본정보·좌표 적재만 실패한 단지다. 수동 등록하지 않고 동기화를 다시 실행한다. */
    KAPT_LOAD_FAILED
}
