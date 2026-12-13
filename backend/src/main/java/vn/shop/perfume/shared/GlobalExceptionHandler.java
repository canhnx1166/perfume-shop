package vn.shop.perfume.shared;

import java.net.URI;
import java.sql.SQLTransientConnectionException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Chuyển mọi lỗi thành ProblemDetail (RFC 9457) với thông điệp tiếng Việt. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Hết kết nối DB: client thử lại sau chừng này giây (pool thường giải phóng nhanh khi truy vấn dài kết thúc). */
    static final int DB_BUSY_RETRY_AFTER_SECONDS = 5;

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        pd.setTitle(ex.title());
        if (ex instanceof OutOfStockException oos) {
            pd.setType(URI.create("urn:problem:out-of-stock"));
            pd.setProperty("sku", oos.sku());
        }
        var res = ResponseEntity.status(ex.status());
        if (ex.retryAfterSeconds() != null) res.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()));
        return res.body(pd);
    }

    /**
     * Pool Hikari hết kết nối (quá connection-timeout): đây là quá tải tạm thời chứ không phải lỗi code, nên trả
     * 503 + Retry-After thay vì 500, và log WARN một dòng (không in stack trace dài cho mỗi request đang xếp hàng).
     */
    @ExceptionHandler(CannotCreateTransactionException.class)
    ResponseEntity<ProblemDetail> handleNoTransaction(CannotCreateTransactionException ex) {
        if (isPoolExhausted(ex)) return dbBusy(ex);
        log.error("Không mở được transaction", ex);
        return ResponseEntity.internalServerError().body(internalError());
    }

    static boolean isPoolExhausted(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SQLTransientConnectionException) return true;
        }
        return false;
    }

    private ResponseEntity<ProblemDetail> dbBusy(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        log.warn("Hết kết nối DB, trả 503: {}", root.getMessage());
        return handleApi(ApiException.unavailable("Hệ thống đang quá tải",
                "Cơ sở dữ liệu đang bận, vui lòng thử lại sau ít giây", DB_BUSY_RETRY_AFTER_SECONDS));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail handleOptimistic(ObjectOptimisticLockingFailureException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Dữ liệu đã bị người khác sửa, hãy tải lại rồi thử lại");
        pd.setTitle("Xung đột phiên bản");
        return pd;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Dữ liệu trùng hoặc vi phạm ràng buộc (ví dụ slug/SKU đã tồn tại)");
        pd.setTitle("Xung đột dữ liệu");
        return pd;
    }

    /** Lưới an toàn: lỗi PS* từ stored function chưa được service tự chuyển. */
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProblemDetail> handleDataAccess(DataAccessException ex) {
        if (isPoolExhausted(ex)) return dbBusy(ex);
        RuntimeException t = DbErrors.translate(ex);
        if (t instanceof ApiException api) return handleApi(api);
        log.error("Lỗi truy cập dữ liệu", ex);
        return ResponseEntity.internalServerError().body(internalError());
    }

    /** Lỗi @Valid trên @RequestBody: trả từng trường sai trong {@code errors}. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> errors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        return ResponseEntity.badRequest().body(validationProblem(errors));
    }

    /** Lỗi ràng buộc trên @PathVariable / @RequestParam (Spring 6.1+ kiểm trực tiếp trên tham số method). */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Lỗi kiểm giá trị trả về (5xx) là lỗi phía server: để mặc định của Spring xử lý
        if (!status.is4xxClientError()) return super.handleHandlerMethodValidationException(ex, headers, status, request);
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getParameterValidationResults().forEach(r -> {
            String name = r.getMethodParameter().getParameterName();
            r.getResolvableErrors().stream().findFirst()
                    .ifPresent(e -> errors.putIfAbsent(name == null ? "param" : name, e.getDefaultMessage()));
        });
        return ResponseEntity.badRequest().body(validationProblem(errors));
    }

    private static ProblemDetail validationProblem(Map<String, String> errors) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Dữ liệu gửi lên không hợp lệ");
        pd.setTitle("Lỗi kiểm tra dữ liệu");
        pd.setProperty("errors", errors);
        return pd;
    }

    private static ProblemDetail internalError() {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Lỗi hệ thống, vui lòng thử lại");
        pd.setTitle("Lỗi hệ thống");
        return pd;
    }
}
