package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobEnqueuer;
import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * field_record를 REQUIRES_NEW로 저장한다.
 * UNIQUE(client_request_id) 충돌은 호출자가 재조회한다.
 * PHOTO 기록이면 같은 트랜잭션에서 사진 작업(BE-015)도 등록한다.
 */
@Component
@RequiredArgsConstructor
public class FieldRecordWriter {

    private final FieldRecordRepository fieldRecordRepository;
    private final PhotoJobEnqueuer photoJobEnqueuer;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public FieldRecord saveAndFlush(FieldRecord record) {
        FieldRecord saved = fieldRecordRepository.saveAndFlush(record);
        photoJobEnqueuer.onRecordCreated(saved);
        return saved;
    }
}
