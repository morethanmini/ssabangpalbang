package com.ssafy.ssabangpalbang.home.repository;

import com.ssafy.ssabangpalbang.study.domain.Study;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface HomeQueryRepository extends Repository<Study, Long> {

    String ACCESSIBLE_STUDY = """
            s.deleted_at IS NULL
            AND (
                s.leader_id = :memberId
                OR EXISTS (
                    SELECT 1
                    FROM study_member member_sm
                    WHERE member_sm.study_id = s.id
                      AND member_sm.member_id = :memberId
                      AND member_sm.status = 'ACTIVE'
                )
            )
            """;

    @Query(
            value = """
                    SELECT sch.start_at AS startAt,
                           sch.meeting_place AS meetingPlace,
                           s.id AS studyId,
                           s.capacity AS capacity,
                           (
                               SELECT COUNT(*)
                               FROM study_member count_sm
                               WHERE count_sm.study_id = s.id
                                 AND count_sm.status = 'ACTIVE'
                           ) AS currentMemberCount,
                           a.name AS apartmentName,
                           a.address AS apartmentAddress,
                           a.district_name AS districtName,
                           a.latitude AS latitude,
                           a.longitude AS longitude,
                           fs.status AS fieldSessionStatus
                    FROM schedule sch
                    JOIN study s ON s.id = sch.study_id
                    JOIN apartment a ON a.id = s.apartment_id
                    LEFT JOIN field_session fs ON fs.study_id = s.id
                    LEFT JOIN field_participant my_fp
                           ON my_fp.session_id = fs.id
                          AND my_fp.member_id = :memberId
                    WHERE sch.status = 'SCHEDULED'
                      AND sch.start_at >= :startOfToday
                      AND s.status IN ('RECRUITING', 'CLOSED', 'IN_PROGRESS')
                      AND (fs.id IS NULL OR fs.status <> 'ENDED')
                      AND (my_fp.id IS NULL OR my_fp.status <> 'ENDED')
                      AND
                    """ + ACCESSIBLE_STUDY + """
                    ORDER BY sch.start_at ASC,
                             sch.id ASC
                    """,
            nativeQuery = true
    )
    List<HomeNextVisitRow> findNextVisit(
            @Param("memberId") Long memberId,
            @Param("startOfToday") Instant startOfToday,
            Pageable pageable
    );

    /**
     * 오늘(Asia/Seoul 0시 이후) 본인이 참여를 마친 임장 중 가장 최근 것.
     * 본인이 먼저 종료했거나 세션 전체가 종료된 경우 모두 포함한다.
     */
    @Query(
            value = """
                    SELECT s.id AS studyId,
                           a.name AS apartmentName,
                           COALESCE(my_fp.ended_at, fs.ended_at) AS endedAt
                    FROM field_session fs
                    JOIN field_participant my_fp
                      ON my_fp.session_id = fs.id
                     AND my_fp.member_id = :memberId
                    JOIN study s ON s.id = fs.study_id
                    JOIN apartment a ON a.id = s.apartment_id
                    WHERE (my_fp.status = 'ENDED' OR fs.status = 'ENDED')
                      AND COALESCE(my_fp.ended_at, fs.ended_at) >= :startOfToday
                      AND
                    """ + ACCESSIBLE_STUDY + """
                    ORDER BY COALESCE(my_fp.ended_at, fs.ended_at) DESC,
                             fs.id DESC
                    """,
            nativeQuery = true
    )
    List<HomeEndedVisitRow> findTodayEndedVisit(
            @Param("memberId") Long memberId,
            @Param("startOfToday") Instant startOfToday,
            Pageable pageable
    );
}
