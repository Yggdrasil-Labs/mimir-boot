package com.yggdrasil.labs.mybatis.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.yggdrasil.labs.mybatis.log.SlowSqlInterceptor;

class MybatisPlusSlowSqlConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(MybatisPlusSlowSqlConfiguration.class));

    @Test
    void defaultsEnableTheInterceptorWithOneSecondThreshold() {
        runner.run(
                context -> {
                    assertNull(context.getStartupFailure());
                    SlowSqlProperties properties = context.getBean(SlowSqlProperties.class);
                    assertTrue(properties.isEnabled());
                    assertEquals(1000, properties.getThresholdMs());
                    assertEquals(1, context.getBeansOfType(SlowSqlInterceptor.class).size());
                });
    }

    @Test
    void disabledStillBindsPropertiesButDoesNotRegisterAnInterceptor() {
        runner.withPropertyValues("mimir.boot.mybatis.slow-sql.enabled=false")
                .run(
                        context -> {
                            assertNull(context.getStartupFailure());
                            assertFalse(context.getBean(SlowSqlProperties.class).isEnabled());
                            assertTrue(context.getBeansOfType(SlowSqlInterceptor.class).isEmpty());
                        });
    }

    @ParameterizedTest
    @CsvSource({
        "true,true",
        "on,true",
        "yes,true",
        "1,true",
        "false,false",
        "off,false",
        "no,false",
        "0,false"
    })
    void slowSqlRegistrationMatchesBoundProperty(String value, boolean enabled) {
        runner.withPropertyValues(
                        "mimir.boot.mybatis.slow-sql.enabled=" + value,
                        "mimir.boot.mybatis.slow-sql.threshold-ms=25")
                .run(
                        context -> {
                            assertNull(context.getStartupFailure());
                            SlowSqlProperties properties = context.getBean(SlowSqlProperties.class);
                            assertEquals(enabled, properties.isEnabled());
                            assertEquals(25, properties.getThresholdMs());
                            assertEquals(
                                    enabled ? 1 : 0,
                                    context.getBeansOfType(SlowSqlInterceptor.class).size());
                        });
    }

    @Test
    void invalidThresholdFailsEvenWhenDisabled() {
        for (String value : new String[] {"0", "-1", "9223372036855"}) {
            runner.withPropertyValues(
                            "mimir.boot.mybatis.slow-sql.enabled=false",
                            "mimir.boot.mybatis.slow-sql.threshold-ms=" + value)
                    .run(context -> assertNotNull(context.getStartupFailure(), value));
        }
    }

    @Test
    void maximumThresholdAndCustomInterceptorAreSupported() {
        SlowSqlInterceptor custom = new SlowSqlInterceptor(12);
        runner.withPropertyValues("mimir.boot.mybatis.slow-sql.threshold-ms=9223372036854")
                .withBean(SlowSqlInterceptor.class, () -> custom)
                .run(
                        context -> {
                            assertNull(context.getStartupFailure());
                            assertEquals(
                                    9223372036854L,
                                    context.getBean(SlowSqlProperties.class).getThresholdMs());
                            assertSame(custom, context.getBean(SlowSqlInterceptor.class));
                        });
    }

    @Test
    void malformedEnabledValueCannotSilentlyDisableTheFeature() {
        runner.withPropertyValues("mimir.boot.mybatis.slow-sql.enabled=invalid")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }
}
