package com.metachat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Границы модулей (§4.4): обязательный verify в CI. */
class ModularityTests {

    static final ApplicationModules modules = ApplicationModules.of(MetaChatApplication.class);

    @Test
    void verifiesModularStructure() {
        modules.verify();
    }
}