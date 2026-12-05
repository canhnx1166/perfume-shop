package vn.shop.perfume.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** STORAGE_TYPE=local (mặc định, ổ đĩa) hoặc s3 (MinIO trong docker-compose.infra.yml). */
@Configuration
class StorageConfig {
    @Bean(destroyMethod = "close")
    @Primary
    @ConditionalOnProperty(name = "app.storage.type", havingValue = "s3")
    S3StorageService s3StorageService(@Value("${app.storage.s3.endpoint}") String endpoint,
                                      @Value("${app.storage.s3.access-key}") String accessKey,
                                      @Value("${app.storage.s3.secret-key}") String secretKey,
                                      @Value("${app.storage.s3.bucket}") String bucket,
                                      @Value("${app.storage.s3.public-url}") String publicUrl,
                                      LocalStorageService local) {
        return new S3StorageService(endpoint, accessKey, secretKey, bucket, publicUrl, local);
    }
}
