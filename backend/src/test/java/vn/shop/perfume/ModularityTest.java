package vn.shop.perfume;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

class ModularityTest {
    static final ApplicationModules MODULES = ApplicationModules.of(PerfumeApplication.class);

    @Test
    void modulesHaveNoCyclesOrIllegalAccess() {
        MODULES.verify();
    }

    /** Sinh sơ đồ module (PlantUML) + Module Canvas vào target/spring-modulith-docs. */
    @Test
    void writeDocumentation() {
        new Documenter(MODULES).writeDocumentation();
    }
}
