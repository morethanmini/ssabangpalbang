-- S15P31F104-289 참여자가 임장을 끝내기 전에 내 기록 공개에 미리 동의한다.
-- 리포트가 만들어지면 이 동의를 report_publication_consent로 옮기고, 작성자 전원이 동의했으면 바로 공개한다.
ALTER TABLE field_participant ADD COLUMN publication_consented_at TIMESTAMPTZ;

COMMENT ON COLUMN field_participant.publication_consented_at IS
    'S15P31F104-289 리포트 생성 전 내 기록 공개 미리 동의 시각. NULL이면 동의하지 않음';
