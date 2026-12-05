package vn.shop.perfume.shared;

import org.springframework.http.HttpStatus;

/** Lỗi nghiệp vụ, được GlobalExceptionHandler chuyển thành ProblemDetail (RFC 9457). */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String title;
    private final Integer retryAfterSeconds;

    public ApiException(HttpStatus status, String title, String detail) {
        this(status, title, detail, null);
    }

    /** retryAfterSeconds != null: thêm header Retry-After (503 quá tải tạm thời, 429...). */
    public ApiException(HttpStatus status, String title, String detail, Integer retryAfterSeconds) {
        super(detail);
        this.status = status;
        this.title = title;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public HttpStatus status() { return status; }
    public String title() { return title; }
    public Integer retryAfterSeconds() { return retryAfterSeconds; }

    /** Hệ thống tạm quá tải / phụ thuộc tạm ngưng: client nên thử lại sau retryAfterSeconds giây. */
    public static ApiException unavailable(String title, String detail, int retryAfterSeconds) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, title, detail, retryAfterSeconds);
    }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy", what);
    }
    public static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, "Xung đột dữ liệu", detail);
    }
    public static ApiException badRequest(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Yêu cầu không hợp lệ", detail);
    }
    public static ApiException unprocessable(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Không xử lý được", detail);
    }
    public static ApiException unauthorized(String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Chưa xác thực", detail);
    }
}
