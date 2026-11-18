package com.ssafy.ssabangpalbang.tts.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.tts.config.TtsProperties;
import com.ssafy.ssabangpalbang.tts.domain.TtsJob;
import com.ssafy.ssabangpalbang.tts.domain.TtsJobStatus;
import com.ssafy.ssabangpalbang.tts.domain.TtsVoice;
import com.ssafy.ssabangpalbang.tts.repository.TtsJobRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

/**
 * 앱이 팔방이 음성을 원할 때 부른다. 같은 문장은 한 번만 만들고, 준비되면 재생 주소를 준다.
 * 앱은 READY가 될 때까지 같은 요청을 몇 번 다시 보낸다(요청할 때마다 GPU가 맡을 우선순위가 올라감).
 */
@Service
@RequiredArgsConstructor
public class TtsSpeechService {

    private static final Logger log = LoggerFactory.getLogger(TtsSpeechService.class);

    private final TtsJobRepository repository;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final TtsProperties properties;
    private final Clock clock;

    public enum State {
        /** 음성 기능이 꺼져 있음. 앱은 문장만 보여 준다. */
        DISABLED,
        /** 말할 것이 없음(사진 분석 실패 등). */
        NONE,
        PREPARING,
        READY,
        FAILED
    }

    public record Speech(State state, String text, String audioUrl, Instant audioUrlExpiresAt) {

        public static Speech none() {
            return new Speech(State.NONE, null, null, null);
        }
    }

    @Transactional
    public Speech request(Long ownerId, TtsVoice voice, String text) {
        if (!properties.enabled()) {
            return new Speech(State.DISABLED, text, null, null);
        }
        Instant now = clock.instant();
        String hash = hash(voice, text);
        repository.upsertRequest(hash, voice.name(), text, ownerId, now, now.minus(properties.retryAfter()));
        TtsJob job = repository.findByTextHash(hash)
                .orElseThrow(() -> new IllegalStateException("tts_job upsert 뒤 행이 없습니다."));
        if (job.getStatus() == TtsJobStatus.FAILED) {
            return new Speech(State.FAILED, text, null, null);
        }
        if (job.getStatus() != TtsJobStatus.DONE) {
            return new Speech(State.PREPARING, text, null, null);
        }
        try {
            MediaAccessUrl url = accessUrlProvider.issue(job.getAudioFileId());
            return new Speech(State.READY, text, url.url(), url.expiresAt());
        } catch (BusinessException exception) {
            // 음성 파일을 못 꺼내면 문장만 보여 준다(재생은 부가 기능).
            log.warn("팔방이 음성 주소를 만들지 못했습니다. ttsJobId={}, code={}",
                    job.getId(), exception.getErrorCode());
            return new Speech(State.FAILED, text, null, null);
        }
    }

    /** 목소리까지 같아야 같은 음성이다. */
    static String hash(TtsVoice voice, String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((voice.name() + "\n" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
