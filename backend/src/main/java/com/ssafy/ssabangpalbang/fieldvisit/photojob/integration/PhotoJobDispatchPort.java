package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;

public interface PhotoJobDispatchPort {

    /** 요청 발행이 확인될 때까지 기다리고, 실패하면 예외를 던진다. */
    void dispatch(PhotoJobDispatchCommand command);
}
