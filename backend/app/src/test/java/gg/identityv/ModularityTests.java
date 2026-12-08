package gg.identityv;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(IdentityVApplication.class);

    @Test
    void verifiesModularStructure() {
        modules.verify();
    }
}
