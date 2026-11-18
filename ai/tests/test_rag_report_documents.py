"""Public allowlist tests for completed report RAG documents."""

from app.rag.report_documents import build_chunk_content, extract_texts


LONG_A = "교통 접근성이 좋아 출퇴근 시간이 짧다는 의견이 많았습니다."
LONG_B = "단지 내 주차 공간이 부족해 저녁 시간대에는 혼잡하다고 합니다."
LONG_C = "인근 초등학교까지 도보 10분 거리라 학부모 만족도가 높았습니다."


def test_chunk_content_is_body_without_apartment_heading() -> None:
    assert build_chunk_content("반포자이", "본문") == "본문"


def test_collects_only_public_report_fields() -> None:
    result_json = {
        "title": "래미안 옥수 리버젠 임장 리포트",
        "summary": LONG_A,
        "analysisTags": ["역세권", "주차 주의"],
        "topPositiveFeatures": [
            {"label": "교통", "summary": LONG_B, "sourceIds": [1, 2]},
        ],
        "categories": [
            {
                "category": "교육",
                "summary": LONG_C,
                "participantOpinions": [
                    {"participantLabel": "참여자 1", "summary": LONG_A},
                ],
            },
        ],
    }

    assert extract_texts(result_json) == [
        "리포트 제목: 래미안 옥수 리버젠 임장 리포트",
        f"종합 요약: {LONG_A}",
        "분석 태그: 역세권, 주차 주의",
        f"긍정 요소 - 교통: {LONG_B}",
        f"카테고리 - 교육: {LONG_C}",
        f"카테고리 - 교육 / 참여자 의견: {LONG_A}",
    ]


def test_private_evidence_and_unknown_keys_are_ignored() -> None:
    private_text = "이 내용은 공개하면 안 되는 참여자의 개인 메모입니다."
    result_json = {
        "summary": LONG_A,
        "personalMemo": private_text,
        "fieldRecords": [
            {
                "textContent": private_text,
                "sttText": private_text,
                "accessUrl": "https://private.example/photo",
                "objectKey": "private/member/7/audio.wav",
            },
        ],
        "evidences": {"rawAudio": private_text},
        "비슷하지도않은키": {"또다른키": private_text},
    }

    texts = extract_texts(result_json)

    assert texts == [f"종합 요약: {LONG_A}"]
    assert private_text not in " ".join(texts)
    assert "private.example" not in " ".join(texts)


def test_private_urls_are_removed_even_from_allowed_text() -> None:
    result_json = {
        "summary": (
            f"{LONG_A} "
            "https://private.example/photo?X-Amz-Signature=secret"
        ),
        "analysisTags": ["s3://private-bucket/object-key", "교통"],
        "topPositiveFeatures": [
            {
                "label": "자료",
                "summary": (
                    f"{LONG_B} private/member/7/audio.wav "
                    "arn:aws:s3:::secret-bucket/raw.wav "
                    "token=secret-value"
                ),
            }
        ],
    }

    texts = extract_texts(result_json)
    combined = " ".join(texts)

    assert "private.example" not in combined
    assert "X-Amz" not in combined
    assert "private-bucket" not in combined
    assert "private/member" not in combined
    assert "secret-bucket" not in combined
    assert "secret-value" not in combined
    assert f"종합 요약: {LONG_A}" in texts


def test_extract_texts_removes_contact_and_unit_number() -> None:
    result_json = {
        "summary": (
            "관리사무소 공지에 101동 1203호 010-9876-5432, "
            "manager@example.com 연락처가 적혀 있었습니다."
        ),
        "topCautionFeatures": [
            {"label": "공지", "summary": f"{LONG_B} 문의 02-123-4567, 1203호"},
        ],
        "categories": [
            {
                "category": "관리",
                "summary": LONG_C,
                "participantOpinions": [
                    {"summary": f"{LONG_A} 102-1504 거주자 의견"},
                ],
            },
        ],
    }

    texts = extract_texts(result_json)
    combined = " ".join(texts)

    for private in ("1203", "9876", "manager@", "123-4567", "1504"):
        assert private not in combined
    assert texts[0] == (
        "종합 요약: 관리사무소 공지에 [호수 비공개] [연락처 비공개], "
        "[이메일 비공개] 연락처가 적혀 있었습니다."
    )
    assert f"주의 요소 - 공지: {LONG_B} 문의 [연락처 비공개], [호수 비공개]" in texts


def test_separator_variants_are_removed_like_backend() -> None:
    # Same vectors as backend PublicTextPrivacyInspectorTest.
    variants = {
        "010 - 1234 - 5678": "[연락처 비공개]",
        "010–1234–5678": "[연락처 비공개]",
        "010~1234~5678": "[연락처 비공개]",
        "010_1234_5678": "[연락처 비공개]",
        "101동-1203호": "[호수 비공개]",
        "101동 / 1203호": "[호수 비공개]",
        "101동–1203": "[호수 비공개]",
        "102–1504": "[호수 비공개]",
        "1203호1204호": "[호수 비공개][호수 비공개]",
        "900101 - 1234567": "[식별번호 비공개]",
        "010/1234/5678": "[연락처 비공개]",
        "010,1234,5678": "[연락처 비공개]",
        "010 / 1234 / 5678": "[연락처 비공개]",
        "82-10-1234-5678": "[연락처 비공개]",
        "101동 제1203호": "[호수 비공개]",
        "101 - 1203": "[호수 비공개]",
        "101/1203": "[호수 비공개]",
        "101_1203": "[호수 비공개]",
        "101동 1203세대": "[호수 비공개]세대",
        "101동 1203 세대": "[호수 비공개] 세대",
        "101동 1203가구": "[호수 비공개]가구",
        "101-1203세대": "[호수 비공개]세대",
        "101-1203 가구": "[호수 비공개] 가구",
    }

    for raw, expected in variants.items():
        summary = f"{LONG_A} 문의 {raw}에 누수"
        assert extract_texts({"summary": summary}) == [
            f"종합 요약: {LONG_A} 문의 {expected}에 누수"
        ], raw


def test_complex_names_dates_and_representative_numbers_are_kept() -> None:
    summary = (
        "래미안 옥수 리버젠 101동 앞, 테헤란로 123, 2026-10-22 임장, "
        "84.97㎡ 12억 3,000만 원, 2호선 도보 10분, 대표번호 1588-1234, "
        "101동 102동 사이, 101동/102동 사이, 101-103동 구간, 600-800미터"
    )

    assert extract_texts({"summary": summary}) == [f"종합 요약: {summary}"]


def test_malformed_public_fields_are_ignored() -> None:
    result_json = {
        "title": 123,
        "summary": [LONG_A],
        "analysisTags": "교통",
        "topPositiveFeatures": {"label": "교통", "summary": LONG_B},
        "categories": [None, {"summary": 100, "participantOpinions": {}}],
    }

    assert extract_texts(result_json) == []


def test_short_summary_is_not_indexed_as_prose() -> None:
    assert extract_texts({"summary": "좋음"}) == []


def test_none_and_empty_result_json_return_empty_list() -> None:
    assert extract_texts(None) == []
    assert extract_texts({}) == []


def test_top_level_list_and_string_are_not_public_report_documents() -> None:
    assert extract_texts([LONG_A, {"summary": LONG_B}]) == []
    assert extract_texts(LONG_A) == []


def test_surrounding_and_repeated_whitespace_is_normalized() -> None:
    assert extract_texts({"summary": f"  {LONG_A}  \n  추가 확인이 필요합니다. "}) == [
        f"종합 요약: {LONG_A} 추가 확인이 필요합니다."
    ]


def test_texts_with_residual_risk_after_redaction_are_not_indexed() -> None:
    # Same vectors as backend PublicTextResidualRiskDetectorTest.
    risky = (
        "문의 ０１０-１２３４-５６７８",
        "연락처 공일공일이삼사오육칠팔",
        "연락처 공일공-일이삼사-오육칠팔",
        "연락처 공일공 일이삼사 오육칠팔",
        "B-1203호 세대 누수",
        "b–902 호 앞",
        "에이-1203호 누수",
        "manager@example 로 연락",
        "manager @ 관리사무소 메일",
        "user＠example.com",
        "계좌 1234567 확인",
    )

    for raw in risky:
        result_json = {
            "title": raw,
            "summary": f"{LONG_A} {raw}",
            "topCautionFeatures": [{"label": raw, "summary": f"{LONG_B} {raw}"}],
            "categories": [
                {
                    "category": "관리",
                    "summary": LONG_C,
                    "participantOpinions": [{"summary": f"{LONG_A} {raw}"}],
                },
            ],
        }

        assert extract_texts(result_json) == [f"카테고리 - 관리: {LONG_C}"], raw


def test_opening_hours_with_leading_zero_are_kept() -> None:
    summary = f"{LONG_A} 관리사무소 운영시간 0900-1800, 토요일 0930-1300입니다."

    assert extract_texts({"summary": summary}) == [f"종합 요약: {summary}"]


def test_placeholders_and_kept_numbers_are_not_residual_risk() -> None:
    summary = (
        f"{LONG_A} 1234[호수 비공개]567, 2020-2026 세대 변화, "
        "총 1200세대, 2026.10.23 방문, 이사 일정과 오일장"
    )

    assert extract_texts({"summary": summary}) == [f"종합 요약: {summary}"]


def test_dates_prices_and_household_counts_are_kept() -> None:
    # Same keep vectors as backend PublicTextPrivacyInspectorTest.
    summary = (
        f"{LONG_A} 임장일 2026/10/23, 관리비 1,200원, 매매가 12억 3,000만 원, "
        "총 15동 1200세대, 15개 동 1200세대, 800-1000세대 규모, "
        "경쟁률 850/1000, 대표번호 1588 - 1234, 공사 이삼일 이사 예정"
    )

    assert extract_texts({"summary": summary}) == [f"종합 요약: {summary}"]


def test_long_korean_digit_text_is_left_out_without_error() -> None:
    assert extract_texts({"summary": "일" * 2000}) == []
    assert extract_texts({"summary": "일-" * 1000}) == []


def test_held_placeholder_field_is_not_indexed() -> None:
    result_json = {
        "title": "[개인정보 확인 필요로 비공개]",
        "summary": "[개인정보 확인 필요로 비공개]",
        "topPositiveFeatures": [
            {"label": "교통", "summary": "[개인정보 확인 필요로 비공개]"},
        ],
        "categories": [{"category": "교육", "summary": LONG_C}],
    }

    assert extract_texts(result_json) == [f"카테고리 - 교육: {LONG_C}"]
