package com.cloudbrain.ai.emr;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Persists clinical consultation audio clips to MinIO (via pure Java S3 SigV4 HTTP PUT, zero extra SDK deps)
 * with transparent fallback to local temp storage when MinIO is offline or unconfigured.
 */
@Slf4j
@Service
public class EmrMediaStorageService {

    private static final DateTimeFormatter AMZ_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter DATE_STAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final String minioEndpoint;
    private final String minioAccessKey;
    private final String minioSecretKey;
    private final String minioBucket;
    private final HttpClient httpClient;

    public EmrMediaStorageService(
            @Value("${MINIO_ENDPOINT:http://127.0.0.1:9002}") String minioEndpoint,
            @Value("${MINIO_ACCESS_KEY:cloudbrain}") String minioAccessKey,
            @Value("${MINIO_SECRET_KEY:}") String minioSecretKey,
            @Value("${MINIO_BUCKET:cloud-brain-medical}") String minioBucket) {
        this.minioEndpoint = minioEndpoint;
        this.minioAccessKey = minioAccessKey;
        this.minioSecretKey = minioSecretKey;
        this.minioBucket = minioBucket;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    }

    public StoredAudioResult storeAudio(MultipartFile file, Long visitId) {
        if (file == null || file.isEmpty()) {
            return null;
        }
        String originalName = file.getOriginalFilename();
        String extension = extractExtension(originalName);
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String fileName = "emr-" + (visitId == null ? "visit" : visitId) + "-"
            + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + extension;
        String objectKey = "emr-audio/" + datePart + "/" + fileName;
        String contentType = StringUtils.hasText(file.getContentType()) ? file.getContentType() : "audio/webm";

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            log.warn("Failed to read uploaded audio bytes: {}", ex.getMessage());
            return null;
        }

        String minioUrl = tryUploadToMinio(objectKey, bytes, contentType);
        if (minioUrl != null) {
            return new StoredAudioResult(minioUrl, objectKey, contentType, bytes, false);
        }

        // Fallback to local temporary storage so voice-to-emr never fails when MinIO is offline
        try {
            Path localDir = Path.of(System.getProperty("java.io.tmpdir"), "cloudbrain-emr-audio", datePart);
            Files.createDirectories(localDir);
            Path target = localDir.resolve(fileName);
            Files.write(target, bytes);
            String localUrl = "local-audio://" + objectKey;
            return new StoredAudioResult(localUrl, objectKey, contentType, bytes, true);
        } catch (IOException ex) {
            log.warn("Failed to persist audio to local fallback dir: {}", ex.getMessage());
            return new StoredAudioResult("memory-audio://" + objectKey, objectKey, contentType, bytes, true);
        }
    }

    private String tryUploadToMinio(String objectKey, byte[] bytes, String contentType) {
        if (!StringUtils.hasText(minioEndpoint) || !StringUtils.hasText(minioAccessKey) || !StringUtils.hasText(minioSecretKey)) {
            return null;
        }
        try {
            String normalizedEndpoint = minioEndpoint.endsWith("/")
                ? minioEndpoint.substring(0, minioEndpoint.length() - 1)
                : minioEndpoint;
            String canonicalUri = "/" + minioBucket + "/" + objectKey;
            URI uri = URI.create(normalizedEndpoint + canonicalUri);
            String hostHeader = uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();

            ZonedDateTime nowUtc = ZonedDateTime.now(ZoneOffset.UTC);
            String amzDate = nowUtc.format(AMZ_DATE_FMT);
            String dateStamp = nowUtc.format(DATE_STAMP_FMT);
            String payloadHash = sha256Hex(bytes);

            String canonicalHeaders = "content-type:" + contentType + "\n"
                + "host:" + hostHeader + "\n"
                + "x-amz-content-sha256:" + payloadHash + "\n"
                + "x-amz-date:" + amzDate + "\n";
            String signedHeaders = "content-type;host;x-amz-content-sha256;x-amz-date";
            String canonicalRequest = "PUT\n" + canonicalUri + "\n\n"
                + canonicalHeaders + "\n"
                + signedHeaders + "\n"
                + payloadHash;

            String region = "us-east-1";
            String credentialScope = dateStamp + "/" + region + "/s3/aws4_request";
            String stringToSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n"
                + credentialScope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

            byte[] signingKey = deriveSigningKey(minioSecretKey, dateStamp, region, "s3");
            String signature = HexFormat.of().formatHex(hmacSha256(signingKey, stringToSign));
            String authorization = "AWS4-HMAC-SHA256 Credential=" + minioAccessKey + "/" + credentialScope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;

            HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", contentType)
                .header("x-amz-content-sha256", payloadHash)
                .header("x-amz-date", amzDate)
                .header("Authorization", authorization)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();

            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return normalizedEndpoint + canonicalUri;
            }
            log.debug("MinIO PUT returned HTTP {}, using local fallback", response.statusCode());
            return null;
        } catch (Exception ex) {
            log.debug("MinIO upload skipped (fallback to local temp): {}", ex.getMessage());
            return null;
        }
    }

    private String extractExtension(String filename) {
        if (!StringUtils.hasText(filename)) {
            return ".webm";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return ".webm";
        }
        String ext = filename.substring(dot).replaceAll("[^a-zA-Z0-9.]", "");
        return ext.isBlank() ? ".webm" : ext;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(data));
    }

    private static byte[] hmacSha256(byte[] key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] deriveSigningKey(String secretKey, String dateStamp, String region, String service) throws Exception {
        byte[] kDate = hmacSha256(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), dateStamp);
        byte[] kRegion = hmacSha256(kDate, region);
        byte[] kService = hmacSha256(kRegion, service);
        return hmacSha256(kService, "aws4_request");
    }

    public record StoredAudioResult(
        String url,
        String objectKey,
        String contentType,
        byte[] bytes,
        boolean storedLocally
    ) {
    }
}
