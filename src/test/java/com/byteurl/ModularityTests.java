package com.byteurl;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Fails the build when a module uses another module's internals or when modules form a cycle. */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(ByteUrlApplication.class);

    @Test
    void verifiesModuleStructure() {
        modules.verify();
    }
}
