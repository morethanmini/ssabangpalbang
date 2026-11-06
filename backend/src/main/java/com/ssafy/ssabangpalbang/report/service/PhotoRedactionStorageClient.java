package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoGatewayProperties;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * FE-004 추가 가림에서 사본 이미지를 받고 새 사본을 올리는 저장소 전송.
 *
 * <p>게이트웨이가 발급한 서명 URL만 쓰며, 운영자가 등록한 저장소 호스트(BM 사진과 같은
 * {@code ssabangpalbang.bm.photos.storage-hosts})가 아니면 보내지 않는다. 리다이렉트는 따르지 않는다.</p>
 */
@Component
@RequiredArgsConstructor
public class PhotoRedactionStorageClient {

    static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final Set<String> UPLOAD_HEADERS = Set.of(
            "content-type",
            "content-md5",
            "x-amz-checksum-sha256",
            "x-amz-checksum-crc32",
            "x-amz-server-side-encryption"
    );
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final BmPhotoGatewayProperties storageProperties;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public byte[] download(String url) {
        HttpRequest request = HttpRequest.newBuilder(validateUrl(url)).timeout(TIMEOUT).GET().build();
        try {
            HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body(); var output = new ByteArrayOutputStream()) {
                if (response.statusCode() != 200
                        || response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_BYTES) {
                    throw unavailable();
                }
                byte[] buffer = new byte[8192];
                int read;
                while ((read = body.read(buffer)) != -1) {
                    if ((long) output.size() + read > MAX_BYTES) {
                        throw unavailable();
                    }
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw unavailable();
        }
    }

    public void upload(MediaPrepareResponse upload, byte[] bytes, String contentType) {
        if (!"PUT".equalsIgnoreCase(upload.method())) {
            throw unavailable();
        }
        Map<String, String> headers = upload.requiredHeaders() == null ? Map.of() : upload.requiredHeaders();
        validateHeaders(headers, contentType);
        HttpRequest.Builder builder = HttpRequest.newBuilder(validateUrl(upload.uploadUrl())).timeout(TIMEOUT);
        headers.forEach(builder::header);
        if (headers.keySet().stream().noneMatch(name -> name.equalsIgnoreCase("content-type"))) {
            builder.header("Content-Type", contentType);
        }
        try {
            HttpResponse<Void> response = http.send(
                    builder.PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),
                    HttpResponse.BodyHandlers.discarding()
            );
            if (response.statusCode() < 200 || response.statusCode() > 299) {
                throw unavailable();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw unavailable();
        }
    }

    URI validateUrl(String value) {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            Set<String> allowed = storageProperties.getStorageHosts();
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || host == null
                    || uri.getRawUserInfo() != null
                    || uri.getFragment() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || allowed == null
                    || allowed.stream().noneMatch(host::equalsIgnoreCase)) {
                throw unavailable();
            }
            return uri;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw unavailable();
        }
    }

    private void validateHeaders(Map<String, String> headers, String contentType) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw unavailable();
            }
            String name = entry.getKey().toLowerCase(Locale.ROOT);
            String value = entry.getValue();
            if (!UPLOAD_HEADERS.contains(name)
                    || value.length() > 500
                    || value.indexOf('\r') >= 0
                    || value.indexOf('\n') >= 0
                    || (name.equals("content-type") && !contentType.equals(value))) {
                throw unavailable();
            }
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.MEDIA_GATEWAY_UNAVAILABLE);
    }
}
