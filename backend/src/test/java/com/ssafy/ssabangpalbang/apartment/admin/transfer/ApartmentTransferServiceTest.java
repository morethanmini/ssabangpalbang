package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository.MergeApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover.MoveCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkEngine;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.DiscardedRule;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.LiveRule;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferRepository.TransactionKeyCount;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request.ApartmentTransferRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 2026-10-26 결정 D1 수동 단지 삭제·이관 서비스 단위 테스트: 규칙·재연결 계획(RULE_APPLY·RULE_UPDATE, 단지 전체 규칙이 동을 덮음),
 * 재연결 미완료 시 삭제하지 않음, 검증(400·409), 적재·다른 관리자 변경 실행 중 409. DB 동작은
 * {@code AdminApartmentTransferPostgresTest}. 값은 모두 가짜다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApartmentTransferServiceTest {

    private static final long MANUAL = 3382L;
    private static final long TARGET = 2107L;

    @Mock
    private ApartmentTransferRepository transferRepository;
    @Mock
    private ApartmentMergeRepository mergeRepository;
    @Mock
    private ApartmentReferenceMover referenceMover;
    @Mock
    private TransactionRelinkEngine relinkEngine;
    @Mock
    private IngestJobRunner ingestJobRunner;
    @Mock
    private PlatformTransactionManager transactionManager;

    private ApartmentTransferService service;

    @BeforeEach
    void setUp() {
        service = new ApartmentTransferService(
                transferRepository, mergeRepository, referenceMover, relinkEngine, ingestJobRunner, transactionManager,
                new ObjectMapper()
        );
        when(ingestJobRunner.runExclusive(any())).thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(mergeRepository.findApartments(anyCollection())).thenReturn(List.of(manual(), target("11680")));
        when(mergeRepository.lockApartments(anyCollection())).thenReturn(List.of(manual(), target("11680")));
        when(mergeRepository.deleteApartments(anyCollection())).thenReturn(1);
        when(referenceMover.move(eq(TARGET), anyList())).thenReturn(new MoveCounts(
                Map.of("apartment_transaction", 0, "study", 1), Map.of("apartment_favorite", 0, "apartment_image", 0)
        ));
        when(transferRepository.insertHistory(anyLong(), anyLong(), any(), any(), anyList(), any(), any(), any(), any()))
                .thenReturn(5L);
    }

    @Test
    void 거래_키와_살아_있는_규칙으로_RULE_UPDATE_RULE_APPLY_단계를_정하고_모두_끝나면_삭제한다() {
        when(transferRepository.countTransactionsByKey(MANUAL)).thenReturn(List.of(
                new TransactionKeyCount("", "", 1),
                new TransactionKeyCount("11680-1", "", 3),
                new TransactionKeyCount("11680-1", "101", 2),
                new TransactionKeyCount("11680-2", "201", 4),
                new TransactionKeyCount("11680-2", "202", 1),
                new TransactionKeyCount("11680-3", "", 5)
        ));
        when(transferRepository.findLiveRules(anyCollection())).thenReturn(List.of(
                new LiveRule(31, "11680-2", "201", MANUAL),
                new LiveRule(32, "11680-3", "", MANUAL)
        ));
        when(relinkEngine.execute(any(RelinkRequest.class), eq(9L))).thenAnswer(invocation -> succeeded());
        when(transferRepository.deleteDeletedRules(MANUAL)).thenReturn(List.of(
                new DiscardedRule(29L, "11680-9", "", "2026-10-01T00:00:00Z")
        ));

        ApartmentTransferResponse response = service.transfer(MANUAL, new ApartmentTransferRequest(TARGET, "정리"), 9L);

        ArgumentCaptor<RelinkRequest> requests = ArgumentCaptor.forClass(RelinkRequest.class);
        verify(relinkEngine, times(4)).execute(requests.capture(), eq(9L));
        // 11680-1: 동 없는 거래가 있어 단지 전체 RULE_APPLY 하나가 101동까지 덮는다.
        // 11680-2: 201동 규칙이 수동 단지를 가리켜 RULE_UPDATE, 규칙 없는 202동은 RULE_APPLY.
        // 11680-3: 단지 전체 규칙이 수동 단지를 가리켜 RULE_UPDATE.
        assertThat(requests.getAllValues())
                .extracting(RelinkRequest::aptSeq, RelinkRequest::aptDong, request -> request.target().type(),
                        request -> request.target().apartmentId(), request -> request.target().ruleId(),
                        RelinkRequest::fromYm, RelinkRequest::toYm)
                .containsExactly(
                        tuple("11680-1", "", "RULE_APPLY", TARGET, null, null, null),
                        tuple("11680-2", "201", "RULE_UPDATE", TARGET, 31L, null, null),
                        tuple("11680-2", "202", "RULE_APPLY", TARGET, null, null, null),
                        tuple("11680-3", "", "RULE_UPDATE", TARGET, 32L, null, null)
                );
        assertThat(requests.getAllValues()).allSatisfy(request ->
                assertThat(request.reason()).startsWith("수동 단지 이관(3382→2107): 정리"));
        verify(relinkEngine, times(4)).preview(any(RelinkRequest.class));
        assertThat(response.status()).isEqualTo(ApartmentTransferResponse.SUCCEEDED);
        assertThat(response.transferHistoryId()).isEqualTo(5L);
        assertThat(response.relinks()).hasSize(4);
        verify(referenceMover).move(TARGET, List.of(MANUAL));
        verify(mergeRepository).deleteApartments(List.of(MANUAL));
        // round1 N1: 수동 단지를 가리키던 지운 규칙은 참조 이전 전에 지우고(대상으로 옮기지 않음) 이력 스냅샷에 남긴다.
        InOrder order = inOrder(transferRepository, referenceMover);
        order.verify(transferRepository).deleteDeletedRules(MANUAL);
        order.verify(referenceMover).move(TARGET, List.of(MANUAL));
        assertThat(response.deletions()).containsEntry("apartment_match_rule", 1).containsEntry("apartment_favorite", 0);
        ArgumentCaptor<String> snapshot = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> deletions = ArgumentCaptor.forClass(String.class);
        verify(transferRepository).insertHistory(eq(MANUAL), eq(TARGET), snapshot.capture(), any(), anyList(), any(),
                deletions.capture(), any(), eq(9L));
        assertThat(snapshot.getValue()).contains(
                "\"discardedMatchRules\":[{\"id\":29,\"aptSeq\":\"11680-9\",\"aptDong\":\"\",\"deletedAt\":\"2026-10-01T00:00:00Z\"}]");
        assertThat(deletions.getValue()).contains("\"apartment_match_rule\":1");
    }

    @Test
    void 재연결이_SUCCEEDED가_아니면_멈추고_수동_단지를_지우지_않는다() {
        when(transferRepository.countTransactionsByKey(MANUAL)).thenReturn(List.of(
                new TransactionKeyCount("11680-1", "", 3),
                new TransactionKeyCount("11680-2", "", 3)
        ));
        when(transferRepository.findLiveRules(anyCollection())).thenReturn(List.of());
        when(relinkEngine.execute(any(RelinkRequest.class), eq(9L)))
                .thenAnswer(invocation -> succeeded())
                .thenAnswer(invocation -> new RelinkResultResponse(42L, "RULE_APPLY", "FAILED", RelinkCounts.EMPTY, 18L));

        ApartmentTransferResponse response = service.transfer(MANUAL, new ApartmentTransferRequest(TARGET, "정리"), 9L);

        assertThat(response.status()).as("앞 단계가 커밋됐으므로 PARTIAL").isEqualTo(ApartmentTransferResponse.PARTIAL);
        assertThat(response.transferHistoryId()).isNull();
        assertThat(response.relinks()).extracting(ApartmentTransferResponse.RelinkResult::status)
                .containsExactly("SUCCEEDED", "FAILED");
        verify(referenceMover, never()).move(anyLong(), anyList());
        verify(mergeRepository, never()).deleteApartments(anyCollection());
        verify(transferRepository, never()).deleteDeletedRules(anyLong());
    }

    @Test
    void 첫_재연결이_FAILED면_FAILED다() {
        when(transferRepository.countTransactionsByKey(MANUAL)).thenReturn(List.of(new TransactionKeyCount("11680-1", "", 3)));
        when(transferRepository.findLiveRules(anyCollection())).thenReturn(List.of());
        when(relinkEngine.execute(any(RelinkRequest.class), eq(9L)))
                .thenReturn(new RelinkResultResponse(42L, "RULE_APPLY", "FAILED", RelinkCounts.EMPTY, null));

        ApartmentTransferResponse response = service.transfer(MANUAL, new ApartmentTransferRequest(TARGET, "정리"), 9L);

        assertThat(response.status()).isEqualTo(ApartmentTransferResponse.FAILED);
        verify(mergeRepository, never()).deleteApartments(anyCollection());
    }

    @Test
    void 같은_아파트로는_이관할_수_없고_잠금도_잡지_않는다() {
        BusinessException rejected = rejected(
                () -> service.transfer(MANUAL, new ApartmentTransferRequest(MANUAL, "정리"), 9L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_TRANSFER_INVALID_TARGET);
        verifyNoInteractions(ingestJobRunner, relinkEngine);
    }

    @Test
    void K_apt_단지는_409_다른_시군구는_400이다() {
        when(mergeRepository.findApartments(anyCollection())).thenReturn(List.of(
                new MergeApartmentRow(MANUAL, "A10000001", ApartmentSource.KAPT, "케이앱트", "서울특별시 강남구 개포로 1",
                        "11680", "개포동", "1168010300", 37.48, 127.05, 100, null),
                target("11680")
        ));
        assertThat(rejected(() -> service.preview(MANUAL, new ApartmentTransferRequest(TARGET, "정리"))).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_TRANSFER_NOT_MANUAL);

        when(mergeRepository.findApartments(anyCollection())).thenReturn(List.of(manual(), target("11650")));
        assertThat(rejected(() -> service.transfer(MANUAL, new ApartmentTransferRequest(TARGET, "정리"), 9L)).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_TRANSFER_DISTRICT_MISMATCH);
        verifyNoInteractions(relinkEngine);
    }

    @Test
    void 적재나_다른_관리자_변경이_실행_중이면_409_ADMIN_APARTMENT_INGEST_RUNNING이다() {
        doThrow(new IngestJobRunningException(77L, "실행 중")).when(ingestJobRunner).runExclusive(any());

        BusinessException rejected = rejected(
                () -> service.transfer(MANUAL, new ApartmentTransferRequest(TARGET, "정리"), 9L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);
        verifyNoInteractions(relinkEngine, referenceMover);
    }

    private static BusinessException rejected(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return (BusinessException) thrown;
    }

    private static RelinkResultResponse succeeded() {
        return new RelinkResultResponse(41L, "RULE_APPLY", "SUCCEEDED", RelinkCounts.EMPTY, 17L);
    }

    private static MergeApartmentRow manual() {
        return new MergeApartmentRow(MANUAL, "MANUAL-0f8fad5b-d9cb-469f-a165-70867728950e", ApartmentSource.MANUAL,
                "수동단지", "서울 강남구 개포로 311", "11680", "개포동", "1168010300", 37.48, 127.05, null, null);
    }

    private static MergeApartmentRow target(String districtCode) {
        return new MergeApartmentRow(TARGET, "A10027136", ApartmentSource.KAPT, "케이앱트단지", "서울특별시 강남구 개포로 311",
                districtCode, "개포동", districtCode + "10300", 37.48, 127.05, 300, 200);
    }
}
