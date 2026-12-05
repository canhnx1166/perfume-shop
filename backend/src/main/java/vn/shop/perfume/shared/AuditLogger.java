package vn.shop.perfume.shared;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class AuditLogger {
    private final JdbcClient jdbc;

    public AuditLogger(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** detailJson phải là JSON hợp lệ hoặc null. */
    public void log(String action, String entity, Object entityId, String detailJson) {
        jdbc.sql("""
                INSERT INTO audit_log(actor, action, entity, entity_id, detail)
                VALUES (:actor, :action, :entity, :entityId, CAST(:detail AS jsonb))
                """)
                .param("actor", CurrentUser.subject().orElse("system"))
                .param("action", action)
                .param("entity", entity)
                .param("entityId", entityId == null ? null : String.valueOf(entityId))
                .param("detail", detailJson)
                .update();
    }
}
