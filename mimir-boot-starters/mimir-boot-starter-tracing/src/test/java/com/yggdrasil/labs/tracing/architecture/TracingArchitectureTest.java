package com.yggdrasil.labs.tracing.architecture;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.yggdrasil.labs.test.arch.MimirArchClasses;
import com.yggdrasil.labs.test.arch.MimirArchRules;

class TracingArchitectureTest {
    @Test
    void productionClassesFollowModuleDependencyDirection() {
        JavaClasses classes = MimirArchClasses.importDirectory(Path.of("target/classes"));
        MimirArchRules.onlyDependOnWithin("com.yggdrasil.labs", "com.yggdrasil.labs.tracing")
                .check(classes);
        MimirArchRules.noCycles("com.yggdrasil.labs.tracing").check(classes);
    }
}
