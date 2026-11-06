package com.ssafy.ssabangpalbang.locationledger.repository;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationLedgerViewAudit;
import org.springframework.data.repository.Repository;

/** 관리자 원장 열람 기록은 쌓기만 한다. */
public interface LocationLedgerViewAuditRepository extends Repository<LocationLedgerViewAudit, Long> {

    LocationLedgerViewAudit save(LocationLedgerViewAudit audit);
}
