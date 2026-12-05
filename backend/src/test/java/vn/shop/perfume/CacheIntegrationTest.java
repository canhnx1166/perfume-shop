package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.shared.CacheNames;

/** Cache Caffeine: đọc lần 2 lấy từ cache; admin sửa thì cache bị xóa (sau commit) và lần đọc sau thấy dữ liệu mới. */
class CacheIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired CacheManager caches;
    @Autowired JsonMapper json;
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> call(String method, String path, String body, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json");
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void brandListIsCachedAndEvictedOnAdminWrite() throws Exception {
        assertThat(caches).isInstanceOf(CaffeineCacheManager.class);
        var cache = caches.getCache(CacheNames.BRANDS);
        cache.clear();
        call("GET", "/api/v1/brands", null, null);
        assertThat(cache.get("all")).as("lần đọc đầu nạp vào cache").isNotNull();

        String token = json.readTree(call("POST", "/api/v1/auth/login",
                "{\"email\":\"admin@test.local\",\"password\":\"admin-password-123\"}", null).body()).get("accessToken").asString();
        String name = "Cache Brand " + Long.toString(System.nanoTime(), 36);
        assertThat(call("POST", "/api/v1/admin/brands", "{\"name\":\"" + name + "\"}", token).statusCode()).isEqualTo(201);

        assertThat(cache.get("all")).as("tạo thương hiệu xóa cache").isNull();
        assertThat(call("GET", "/api/v1/brands", null, null).body()).contains(name);
    }
}
