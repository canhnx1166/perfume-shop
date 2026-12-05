package vn.shop.perfume.catalog;

import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

/**
 * Lưu ảnh lên MinIO (hoặc bất kỳ dịch vụ S3 nào) qua AWS SDK. URL trả về dạng {publicUrl}/{key}
 * (mặc định /media/... — Next.js chuyển tiếp sang bucket), nên đổi máy chủ lưu trữ không phải sửa DB.
 * MinIO tắt hoặc lỗi: ghi tạm xuống ổ đĩa (LocalStorageService) để admin vẫn upload được. Ảnh cũ trên ổ đĩa
 * vẫn phục vụ ở /uploads/** như trước.
 */
class S3StorageService implements StorageService, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);
    private final S3Client s3;
    private final String bucket;
    private final String publicUrl;
    private final StorageService fallback;
    private volatile boolean bucketReady;

    S3StorageService(String endpoint, String accessKey, String secretKey, String bucket, String publicUrl, StorageService fallback) {
        this.s3 = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(java.time.Duration.ofSeconds(2))
                        .socketTimeout(java.time.Duration.ofSeconds(10)))
                .build();
        this.bucket = bucket;
        this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        this.fallback = fallback;
        ensureBucket();
    }

    /** Tạo bucket nếu chưa có và cho phép đọc công khai (chỉ GetObject) để trình duyệt tải ảnh. */
    synchronized boolean ensureBucket() {
        if (bucketReady) return true;
        try {
            try {
                s3.headBucket(b -> b.bucket(bucket));
            } catch (NoSuchBucketException e) {
                s3.createBucket(b -> b.bucket(bucket));
                log.info("Đã tạo bucket {}", bucket);
            }
            String policy = """
                    {"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"AWS":["*"]},
                    "Action":["s3:GetObject"],"Resource":["arn:aws:s3:::%s/*"]}]}""".formatted(bucket);
            s3.putBucketPolicy(b -> b.bucket(bucket).policy(policy));
            bucketReady = true;
        } catch (RuntimeException e) {
            log.warn("MinIO/S3 chưa sẵn sàng ({}), ảnh mới sẽ lưu tạm trên ổ đĩa", e.getMessage());
        }
        return bucketReady;
    }

    @Override
    public String put(String key, byte[] data, String contentType) {
        if (ensureBucket()) {
            try {
                s3.putObject(b -> b.bucket(bucket).key(key).contentType(contentType)
                        .cacheControl("public, max-age=2592000, immutable"), RequestBody.fromBytes(data));
                return publicUrl + "/" + key;
            } catch (RuntimeException e) {
                log.warn("Ghi {} lên MinIO lỗi ({}), lưu tạm trên ổ đĩa", key, e.getMessage());
                bucketReady = false;
            }
        }
        return fallback.put(key, data, contentType);
    }

    @Override
    public boolean delete(String key) {
        boolean removed = fallback.delete(key);
        try {
            s3.deleteObject(b -> b.bucket(bucket).key(key));
            return true;
        } catch (RuntimeException e) {
            return removed;
        }
    }

    @Override
    public String name() { return "s3:" + bucket; }

    @Override
    public void close() { s3.close(); }
}
