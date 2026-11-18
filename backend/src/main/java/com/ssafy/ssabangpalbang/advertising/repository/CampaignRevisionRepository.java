package com.ssafy.ssabangpalbang.advertising.repository;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignRevision;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface CampaignRevisionRepository extends JpaRepository<CampaignRevision,Long> {
    Optional<CampaignRevision> findByCampaignIdAndRevision(Long campaignId,Integer revision);
}
