package com.ssafy.ssabangpalbang.residenceevidence.repository;

import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceAccessLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResidenceEvidenceAccessLogRepository extends JpaRepository<ResidenceEvidenceAccessLog, Long> {
}
