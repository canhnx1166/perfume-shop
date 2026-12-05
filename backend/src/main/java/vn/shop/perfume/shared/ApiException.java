package vn.shop.perfume.shared;

import org.springframework.http.HttpStatus;

/** Lỗi nghiệp vụ, được GlobalExceptionHandler chuyển thành ProblemDetail (RFC 9457). */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String title;

    public ApiException(HttpStatus status, String title, String detail) {
        super(detail);
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() { return status; }
    public String title() { return title; }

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
