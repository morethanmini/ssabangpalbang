package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Counts;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Item;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Marker;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.State;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 당일 임장 현황 집계(MENTOR-11). 읽기 전용이며 스터디 일정·임장 세션·단지 원본만 본다.
 * 회원 테이블은 건드리지 않고 참여 중인 사람 수만 센다.
 */
@Service
@RequiredArgsConstructor
public class FieldVisitOverviewService {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 오늘 기준 이 일수를 벗어난 날짜는 400. 지도 화면이 가까운 날짜를 보는 용도라는 기술 한계다. */
    static final int MAX_DAYS_FROM_TODAY = 366;

    private static final String ROWS_SQL = """
            SELECT st.id AS study_id, st.title, st.status AS study_status,
                   sc.start_at AS scheduled_start_at, sc.status AS schedule_status,
                   fs.started_at AS session_started_at, fs.ended_at AS session_ended_at,
                   fs.status AS session_status,
                   a.id AS apartment_id, a.name AS apartment_name, a.district_name,
                   a.latitude, a.longitude,
                   (SELECT count(*) FROM field_participant fp
                     WHERE fp.session_id = fs.id AND fp.status = 'IN_PROGRESS') AS active_count
              FROM study st
              JOIN apartment a ON a.id = st.apartment_id
              LEFT JOIN schedule sc ON sc.study_id = st.id
              LEFT JOIN field_session fs ON fs.study_id = st.id
             WHERE st.deleted_at IS NULL
               AND ((sc.start_at >= :from AND sc.start_at < :to)
                 OR (fs.started_at >= :from AND fs.started_at < :to)
                 OR (CAST(:today AS boolean) AND fs.status = 'IN_PROGRESS'))
             ORDER BY COALESCE(fs.started_at, sc.start_at), st.id
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    @Transactional(readOnly = true)
    public FieldVisitOverviewResponse overview(LocalDate requestedDate) {
        Instant now = clock.instant();
        LocalDate today = now.atZone(KST).toLocalDate();
        LocalDate date = requestedDate == null ? today : requestedDate;
        if (Math.abs(ChronoUnit.DAYS.between(today, date)) > MAX_DAYS_FROM_TODAY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        OffsetDateTime from = date.atStartOfDay(KST).toOffsetDateTime();
        OffsetDateTime to = date.plusDays(1).atStartOfDay(KST).toOffsetDateTime();

        List<Row> rows = jdbc.sql(ROWS_SQL)
                .param("from", from)
                .param("to", to)
                .param("today", date.equals(today))
                .query(FieldVisitOverviewService::mapRow)
                .list();

        List<Item> items = new ArrayList<>();
        Map<Long, MarkerAcc> markers = new LinkedHashMap<>();
        int[] total = new int[4];
        for (Row row : rows) {
            State state = classify(row.studyStatus, row.scheduleStatus, row.sessionStatus);
            boolean overdue = state == State.SCHEDULED && row.scheduledStartAt != null
                    && row.scheduledStartAt.toInstant().isBefore(now);
            items.add(new Item(row.studyId, row.title, state, row.scheduledStartAt, row.sessionStartedAt,
                    row.sessionEndedAt, row.apartmentId, row.apartmentName, row.districtName,
                    state == State.IN_PROGRESS ? row.activeCount : 0, overdue));
            total[state.ordinal()]++;
            markers.computeIfAbsent(row.apartmentId, id -> new MarkerAcc(row)).counts[state.ordinal()]++;
        }
        List<Marker> markerList = markers.values().stream().map(MarkerAcc::toMarker).toList();
        return new FieldVisitOverviewResponse(date, OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                toCounts(total), items, markerList);
    }

    /**
     * 임장 세션이 가장 믿을 만한 현재 상태라 먼저 보고, 없으면 일정·스터디 상태로 정한다.
     * 시작 시각이 지났어도 세션이 없으면 예정으로 두고 지연 여부는 호출부가 따로 표시한다.
     */
    static State classify(String studyStatus, String scheduleStatus, String sessionStatus) {
        if ("IN_PROGRESS".equals(sessionStatus)) {
            return State.IN_PROGRESS;
        }
        if (sessionStatus != null) {
            return State.ENDED;
        }
        if ("CANCELED".equals(scheduleStatus) || "CANCELED".equals(studyStatus)) {
            return State.CANCELED;
        }
        if ("COMPLETED".equals(scheduleStatus)) {
            return State.ENDED;
        }
        return State.SCHEDULED;
    }

    /** 위·경도가 범위 안이고 (0,0)이 아니면 사용한다. 지역 제한 정책은 미정이라 걸러내지 않는다. */
    static boolean validCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && latitude >= -90 && latitude <= 90 && longitude >= -180 && longitude <= 180
                && !(latitude == 0 && longitude == 0);
    }

    private static Counts toCounts(int[] counts) {
        return new Counts(counts[State.SCHEDULED.ordinal()], counts[State.IN_PROGRESS.ordinal()],
                counts[State.ENDED.ordinal()], counts[State.CANCELED.ordinal()]);
    }

    private static Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(rs.getLong("study_id"), rs.getString("title"), rs.getString("study_status"),
                time(rs, "scheduled_start_at"), rs.getString("schedule_status"),
                time(rs, "session_started_at"), time(rs, "session_ended_at"), rs.getString("session_status"),
                rs.getLong("apartment_id"), rs.getString("apartment_name"), rs.getString("district_name"),
                rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getInt("active_count"));
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : OffsetDateTime.ofInstant(value.toInstant(), ZoneOffset.UTC);
    }

    private record Row(
            long studyId, String title, String studyStatus,
            OffsetDateTime scheduledStartAt, String scheduleStatus,
            OffsetDateTime sessionStartedAt, OffsetDateTime sessionEndedAt, String sessionStatus,
            long apartmentId, String apartmentName, String districtName,
            double latitude, double longitude, int activeCount
    ) {
    }

    private static final class MarkerAcc {
        private final Row first;
        private final int[] counts = new int[4];

        private MarkerAcc(Row first) {
            this.first = first;
        }

        private Marker toMarker() {
            boolean valid = validCoordinate(first.latitude, first.longitude);
            return new Marker(first.apartmentId, first.apartmentName, valid,
                    valid ? first.latitude : null, valid ? first.longitude : null, toCounts(counts));
        }
    }
}
