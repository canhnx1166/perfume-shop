package vn.shop.perfume.shared;

import java.sql.SQLException;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * Đọc lỗi do stored function ném ra (RAISE EXCEPTION ... USING ERRCODE = 'PSxxx', xem V3__db_functions.sql)
 * và chuyển thành ApiException với thông điệp tiếng Việt lấy nguyên từ PostgreSQL.
 */
public final class DbErrors {
    public static final String OUT_OF_STOCK = "PS001";
    public static final String COUPON_REJECTED = "PS002";
    public static final String STOCK_INVARIANT = "PS003";
    public static final String NOT_FOUND = "PS004";

    private DbErrors() {}

    public static Optional<SQLException> sqlException(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof SQLException s) return Optional.of(s);
        }
        return Optional.empty();
    }

    /** SQLSTATE của lỗi (vd. "PS001"), hoặc null nếu không phải lỗi SQL. */
    public static String sqlState(Throwable t) {
        return sqlException(t).map(SQLException::getSQLState).orElse(null);
    }

    /** Thông điệp gốc của RAISE EXCEPTION (bỏ tiền tố "ERROR: " và các dòng Where/Detail của driver). */
    public static String message(Throwable t) {
        String m = sqlException(t).map(SQLException::getMessage).orElse(t.getMessage());
        if (m == null) return "";
        int nl = m.indexOf('\n');
        if (nl >= 0) m = m.substring(0, nl);
        return m.startsWith("ERROR: ") ? m.substring(7) : m;
    }

    /** Lỗi nghiệp vụ từ function (mã PS*) -> ApiException; lỗi khác giữ nguyên. */
    public static RuntimeException translate(RuntimeException e) {
        String state = sqlState(e);
        if (state == null || !state.startsWith("PS")) return e;
        return switch (state) {
            case OUT_OF_STOCK -> new ApiException(HttpStatus.CONFLICT, "Hết hàng", message(e));
            case COUPON_REJECTED -> ApiException.unprocessable(message(e));
            case NOT_FOUND -> ApiException.notFound(message(e));
            default -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Lỗi dữ liệu", message(e));
        };
    }
}
