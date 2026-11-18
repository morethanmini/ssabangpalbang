package com.ssafy.ssabangpalbang.loan.domain.policy;

import com.ssafy.ssabangpalbang.loan.domain.policy.DidimdolRules.HouseCaps;
import com.ssafy.ssabangpalbang.loan.domain.policy.DidimdolRules.LimitVersion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 정책대출 규칙표. 모든 값은 공식 페이지 원문을 직접 확인한 것이다
 * (확인 기록: {@code privateDocs/dev-loop/S15P31F104-27/official-rules-20261109.md}).
 *
 * <p>공식 원문에서 확인하지 못한 조건은 여기에 넣지 않고 기관 심사 항목으로만 안내한다.</p>
 *
 * <p><b>버전 보관 절차.</b> 매매계약일로 갈리는 디딤돌 한도는 이전 기준이 아직 적용되므로 버전을 모두
 * 상수로 둔다({@link DidimdolRules#limitVersions()}). 그 밖의 규칙은 현재 버전 하나만 판정에 쓰고 이전 값은
 * git 이력으로 보관한다. 규칙이 개정되면 공식 원문을 다시 확인해 (1) 이전 버전 상수를 지우지 않고 남기며
 * (2) 새 버전 상수(새 version id·확인일·시행일)를 추가하고 (3) 개정 전 신청·계약에 이전 기준이 적용되는
 * 경우 날짜 등으로 버전을 고르는 선택 로직과 개정 전후 테스트를 추가한다.</p>
 */
public final class PolicyLoanRuleCatalog {

    private static final LocalDate CHECKED_ON = LocalDate.of(2026, 11, 9);

    public static final BogeumjariRules BOGEUMJARI = new BogeumjariRules(
            new RuleSource(
                    "hf-bogeumjari-20261109",
                    "https://www.hf.go.kr/ko/sub01/sub01_01_01.do",
                    CHECKED_ON,
                    null),
            19,
            600_000_000L,
            1,
            70_000_000L,
            List.of(85_000_000L, 90_000_000L, 100_000_000L),
            70_000_000L,
            90_000_000L,
            100_000_000L,
            "공식 안내 최대 3.6억원(다자녀·전세사기피해자 4억원, 생애최초 4.2억원), LTV 최대 70%, DTI 최대 60%. "
                    + "규제지역은 LTV·DTI가 차감될 수 있고 부채·담보 평가에 따라 실제 한도는 더 적을 수 있습니다.",
            "이번 주택 외 1주택을 가진 경우 대체취득을 위한 일시적 2주택(구입용도에 한함)으로 "
                    + "기존주택을 대출실행일로부터 3년 이내 처분하는 조건이 붙을 수 있어 기관 확인이 필요합니다.",
            List.of(
                    "신용평가점수(CB 271점 이상)와 신용정보관리규약상 정보 유무",
                    "일시적 2주택(대체취득, 구입용도) 기존주택 처분 조건(대출실행일로부터 3년 이내)",
                    "자금용도별 신청 시기(구입용도는 소유권 이전 등기일로부터 3개월 이내)",
                    "수도권·규제지역 주택은 대출 실행 후 6개월 이내 전입과 입증서류 제출",
                    "담보주택 평가액(시세·감정평가액·매매가액 중 하나라도 6억원 초과 시 제외)"),
            "최종 심사와 승인은 한국주택금융공사와 취급 금융기관이 합니다. "
                    + "이 결과는 공식 안내 기준의 참고 정보이며 대출 여부·한도·금리를 정하지 않습니다.");

    public static final DidimdolRules DIDIMDOL = new DidimdolRules(
            new RuleSource(
                    "myhome-didimdol-20261109",
                    "https://www.myhome.go.kr/hws/portal/cont/selectSteppingStoneLoanView.do",
                    CHECKED_ON,
                    null),
            19,
            30,
            60_000_000L,
            70_000_000L,
            85_000_000L,
            511_000_000L,
            "2026년도 기준",
            new HouseCaps(new BigDecimal("85"), new BigDecimal("100"), 500_000_000L, 600_000_000L),
            new HouseCaps(new BigDecimal("60"), new BigDecimal("70"), 300_000_000L, null),
            "만 30세 이상 미혼 단독세대주는 호당 1.5억원(생애최초 주택구입자 2억원) 이내입니다.",
            List.of(
                    new LimitVersion("didimdol-limit-before-20250628", null, LocalDate.of(2025, 6, 27),
                            250_000_000L, 300_000_000L, 400_000_000L),
                    new LimitVersion("didimdol-limit-from-20250628", LocalDate.of(2025, 6, 28), null,
                            200_000_000L, 240_000_000L, 320_000_000L)),
            "LTV 70%(생애최초 주택구입자 80%, 단 수도권·규제지역 70%, 토지임대부 분양주택 60%), DTI 60% 이내이며 "
                    + "매매(분양)가격을 넘을 수 없습니다.",
            List.of(
                    "주택도시기금대출·은행 주택담보대출 중복 이용 여부",
                    "신용평가와 신용정보관리규약상 정보 유무",
                    "신청 시기(소유권 이전 등기 전, 등기 후에는 접수일로부터 3개월 이내)",
                    "대출 후 1개월 내 전입·2년 이상 실거주, 대출기간 중 1주택 유지 의무",
                    "신혼가구·생애최초 등 구분의 세부 정의"),
            "최종 심사와 승인은 주택도시기금 수탁은행(주택도시보증공사 심사 포함)이 합니다. "
                    + "이 결과는 공식 안내 기준의 참고 정보이며 대출 여부·한도·금리를 정하지 않습니다.");

    private PolicyLoanRuleCatalog() {
    }
}
