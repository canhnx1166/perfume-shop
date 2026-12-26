package vn.shop.perfume.assistant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class McpAccessConfigTest {
    @Test
    void refusesMissingOrShortKey() {
        assertThatThrownBy(() -> new McpAccessConfig("")).hasMessageContaining("MCP_API_KEY");
        assertThatThrownBy(() -> new McpAccessConfig("ngan")).hasMessageContaining("MCP_API_KEY");
        assertThatCode(() -> new McpAccessConfig("x".repeat(32))).doesNotThrowAnyException();
    }
}
