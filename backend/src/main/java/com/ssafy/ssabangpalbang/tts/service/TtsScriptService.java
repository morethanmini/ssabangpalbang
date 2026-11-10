package com.ssafy.ssabangpalbang.tts.service;

import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftResponse;
import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.report.service.ReportDetailService;
import com.ssafy.ssabangpalbang.tts.domain.TtsVoice;
import com.ssafy.ssabangpalbang.tts.repository.TtsScriptQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 세 시점(AI-019)의 문장을 만들고 음성을 요청한다. 접근 검사는 기존 조회 서비스(리포트 상세·사진 초안)를 그대로 쓴다.
 * 문장 만들기·접근 검사는 음성 기능이 꺼져 있어도 똑같이 한다(같은 권한 규칙).
 */
@Service
@RequiredArgsConstructor
public class TtsScriptService {

    private static final String ANALYSIS_SUCCEEDED = "SUCCEEDED";

    private final ReportDetailService reportDetailService;
    private final PhotoDraftService photoDraftService;
    private final TtsScriptQueryRepository queryRepository;
    private final TtsSpeechService speechService;

    /** 리포트 요약 듣기. 리포트를 볼 수 있는 사람만. */
    public TtsSpeechService.Speech reportSummary(Long memberId, Long reportId) {
        String summary = reportDetailService.getDetail(memberId, reportId).summary();
        return speechService.request(memberId, TtsVoice.CALM, TtsScripts.reportSummary(summary));
    }

    /** 임장 마무리 요약. 이 리포트의 임장에 참여한 사람만, 자기 기록으로. */
    public TtsSpeechService.Speech visitWrapUp(Long memberId, Long reportId) {
        TtsScriptQueryRepository.VisitStats stats = queryRepository.findVisitStats(reportId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_FOUND));
        List<TtsScriptQueryRepository.ChecklistLine> unchecked = stats.items().stream()
                .filter(line -> !line.checked()).toList();
        String text = TtsScripts.visitWrapUp(
                stats.items().size(),
                stats.items().size() - unchecked.size(),
                stats.photos(),
                stats.recordings(),
                unchecked.size(),
                unchecked.stream().filter(TtsScriptQueryRepository.ChecklistLine::readable)
                        .map(TtsScriptQueryRepository.ChecklistLine::title).toList()
        );
        return speechService.request(memberId, TtsVoice.BASIC, text);
    }

    /** 사진 분석 결과. 분석이 성공했을 때만 말하고(실패·대체 결과는 조용히), 추천이 없으면 "추천 없음"을 말한다. */
    public TtsSpeechService.Speech photoSuggestions(Long memberId, Long studyId, Long draftId) {
        PhotoDraftResponse draft = photoDraftService.get(studyId, memberId, draftId);
        if (draft.analysis() == null || !ANALYSIS_SUCCEEDED.equals(draft.analysis().state())) {
            return TtsSpeechService.Speech.none();
        }
        List<PhotoDraftResponse.Suggestion> suggestions = draft.suggestions() == null ? List.of() : draft.suggestions();
        Map<Long, String> checklistTitles = queryRepository.findReadableTitles(suggestions.stream()
                .filter(PhotoDraftResponse.Suggestion::inChecklist)
                .map(PhotoDraftResponse.Suggestion::checklistItemId)
                .filter(Objects::nonNull)
                .toList());
        List<String> titles = new ArrayList<>();
        for (PhotoDraftResponse.Suggestion suggestion : suggestions) {
            // 전체 목록(카탈로그) 항목 제목은 서비스가 만든 글이다.
            String title = suggestion.inChecklist() ? checklistTitles.get(suggestion.checklistItemId()) : suggestion.itemTitle();
            if (title != null) {
                titles.add(title);
            }
        }
        String observation = suggestions.isEmpty() ? null : suggestions.get(0).observationText();
        return speechService.request(memberId, TtsVoice.BASIC,
                TtsScripts.photoSuggestions(observation, titles, suggestions.size()));
    }
}
