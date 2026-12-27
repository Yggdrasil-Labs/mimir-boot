package com.yggdrasil.labs.web.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;

/** 验证 Jackson 严格日期解析、未知属性优先级与启动期时区校验契约。 */
class JacksonConfigTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-01-01T00:00:00Z");

    private final WebApplicationContextRunner runner =
            new WebApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    JacksonAutoConfiguration.class,
                                    HttpMessageConvertersAutoConfiguration.class,
                                    WebMvcAutoConfiguration.class,
                                    WebAutoConfiguration.class,
                                    MimirDateTimeWebMvcAutoConfiguration.class));

    @ParameterizedTest
    @CsvSource({"2024-02-29,2024-02-29", "2026-04-30,2026-04-30"})
    void validDatesRoundTripConsistentlyAcrossJsonQueryAndForm(String input, String expected) {
        runner.withUserConfiguration(DateEndpointController.class)
                .run(
                        context -> {
                            MockMvc mvc = mvcOf(context);
                            DateEndpointController controller =
                                    context.getBean(DateEndpointController.class);
                            controller.hits.set(0);

                            mvc.perform(
                                            post("/dates/json")
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content(
                                                            "{\"date\":\""
                                                                    + input
                                                                    + "\",\"dateTime\":\""
                                                                    + input
                                                                    + " 12:30:45\"}"))
                                    .andExpect(status().isOk())
                                    .andExpect(
                                            content()
                                                    .json(
                                                            "{\"date\":\""
                                                                    + expected
                                                                    + "\",\"dateTime\":\""
                                                                    + expected
                                                                    + " 12:30:45\"}"));
                            mvc.perform(get("/dates/query").param("date", input))
                                    .andExpect(status().isOk())
                                    .andExpect(content().string(expected));
                            mvc.perform(get("/dates/form").param("date", input))
                                    .andExpect(status().isOk())
                                    .andExpect(content().string(expected));
                            assertThat(controller.hits.get()).isEqualTo(3);
                        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2025-02-29", "2026-04-31"})
    void invalidDatesAreRejectedAcrossJsonQueryAndFormWithoutEnteringController(String invalid) {
        runner.withUserConfiguration(DateEndpointController.class)
                .run(
                        context -> {
                            MockMvc mvc = mvcOf(context);
                            DateEndpointController controller =
                                    context.getBean(DateEndpointController.class);
                            controller.hits.set(0);

                            mvc.perform(
                                            post("/dates/json")
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content(
                                                            "{\"date\":\""
                                                                    + invalid
                                                                    + "\",\"dateTime\":\""
                                                                    + invalid
                                                                    + " 12:30:45\"}"))
                                    .andExpect(status().isBadRequest());
                            mvc.perform(
                                            post("/dates/json")
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content("{\"date\":\"" + invalid + "\"}"))
                                    .andExpect(status().isBadRequest());
                            mvc.perform(get("/dates/query").param("date", invalid))
                                    .andExpect(status().isBadRequest());
                            mvc.perform(get("/dates/form").param("date", invalid))
                                    .andExpect(status().isBadRequest());
                            assertThat(controller.hits.get()).isZero();
                        });
    }

    @Test
    void fieldJsonFormatRemainsEffectiveAndInvalidPatternsFailAtStartup() {
        runner.run(
                context -> {
                    ObjectMapper mapper = context.getBean(ObjectMapper.class);
                    CustomDateDto dto =
                            mapper.readValue(
                                    "{\"customDate\":\"2026/05/20\"}", CustomDateDto.class);
                    assertThat(dto.customDate()).isEqualTo(LocalDate.of(2026, 5, 20));
                });

        for (String property :
                new String[] {
                    "mimir.boot.web.serialization.date-format",
                    "mimir.boot.web.serialization.time-format",
                    "mimir.boot.web.serialization.date-time-format"
                }) {
            runner.withPropertyValues(property + "=   ")
                    .run(
                            context -> {
                                assertThat(context).hasFailed();
                                assertHasIllegalArgumentContaining(
                                        context.getStartupFailure(), property);
                            });
        }
    }

    @Test
    void unconfiguredUnknownPropertyFlagRespectsBootDefaultAndExplicitBootSetting() {
        runner.run(
                context -> {
                    ObjectMapper mapper = context.getBean(ObjectMapper.class);
                    assertThat(mapper.readValue("{\"name\":\"ok\",\"extra\":1}", PlainDto.class))
                            .isEqualTo(new PlainDto("ok"));
                });

        runner.withPropertyValues("spring.jackson.deserialization.fail-on-unknown-properties=true")
                .run(
                        context -> {
                            ObjectMapper mapper = context.getBean(ObjectMapper.class);
                            assertThatThrownBy(
                                            () ->
                                                    mapper.readValue(
                                                            "{\"name\":\"ok\",\"extra\":1}",
                                                            PlainDto.class))
                                    .isInstanceOf(UnrecognizedPropertyException.class);
                        });
    }

    @Test
    void explicitUnknownPropertyFlagOverridesBootWhileAnnotationsAndCustomizersWin() {
        runner.withPropertyValues("mimir.boot.web.serialization.ignore-unknown-properties=false")
                .run(
                        context -> {
                            ObjectMapper mapper = context.getBean(ObjectMapper.class);
                            assertThatThrownBy(
                                            () ->
                                                    mapper.readValue(
                                                            "{\"name\":\"ok\",\"extra\":1}",
                                                            PlainDto.class))
                                    .isInstanceOf(UnrecognizedPropertyException.class);
                            assertThat(
                                            mapper.readValue(
                                                    "{\"name\":\"ok\",\"extra\":1}",
                                                    IgnoreUnknownDto.class))
                                    .isEqualTo(new IgnoreUnknownDto("ok"));
                        });

        runner.withPropertyValues(
                        "spring.jackson.deserialization.fail-on-unknown-properties=true",
                        "mimir.boot.web.serialization.ignore-unknown-properties=true")
                .run(
                        context -> {
                            ObjectMapper mapper = context.getBean(ObjectMapper.class);
                            assertThat(
                                            mapper.readValue(
                                                    "{\"name\":\"ok\",\"extra\":1}",
                                                    PlainDto.class))
                                    .isEqualTo(new PlainDto("ok"));
                        });

        runner.withPropertyValues("mimir.boot.web.serialization.ignore-unknown-properties=false")
                .withUserConfiguration(OverrideUnknownCustomizerConfig.class)
                .run(
                        context -> {
                            ObjectMapper mapper = context.getBean(ObjectMapper.class);
                            assertThat(
                                            mapper.readValue(
                                                    "{\"name\":\"ok\",\"extra\":1}",
                                                    PlainDto.class))
                                    .isEqualTo(new PlainDto("ok"));
                        });
    }

    @ParameterizedTest
    @CsvSource({
        "Asia/Shanghai,2026-01-01 08:00:00",
        "GMT,2026-01-01 00:00:00",
        "UTC,2026-01-01 00:00:00",
        "GMT+8,2026-01-01 08:00:00",
        "GMT+8:00,2026-01-01 08:00:00",
        "GMT+8:30,2026-01-01 08:30:00",
        "UTC+08:00,2026-01-01 08:00:00",
        "UT-04:00,2025-12-31 20:00:00",
        "+08:00,2026-01-01 08:00:00",
        "CTT,2026-01-01 08:00:00"
    })
    void validTimeZonesFormatDatesWithoutChangingLocalDate(String zone, String expectedDate) {
        runner.withPropertyValues(
                        "mimir.boot.web.serialization.time-zone=" + zone,
                        "spring.jackson.date-format=yyyy-MM-dd HH:mm:ss")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            ObjectMapper mapper = context.getBean(ObjectMapper.class);
                            String serialized = mapper.writeValueAsString(Date.from(FIXED_INSTANT));
                            assertThat(serialized).isEqualTo("\"" + expectedDate + "\"");
                            assertThat(mapper.writeValueAsString(LocalDate.of(2026, 1, 1)))
                                    .isEqualTo("\"2026-01-01\"");
                        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"Asia/Shangahi", "GMT+25:00", "+08:00:30", "UTC+08:00:30", "   "})
    void invalidTimeZonesFailFastAtStartup(String invalidZone) {
        runner.withPropertyValues("mimir.boot.web.serialization.time-zone=" + invalidZone)
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertHasIllegalArgumentContaining(
                                    context.getStartupFailure(),
                                    "mimir.boot.web.serialization.time-zone");
                        });
    }

    private static MockMvc mvcOf(
            org.springframework.boot.test.context.assertj.AssertableWebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext()).build();
    }

    private static void assertHasIllegalArgumentContaining(
            Throwable failure, String expectedMessage) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof IllegalArgumentException
                    && current.getMessage() != null
                    && current.getMessage().contains(expectedMessage)) {
                return;
            }
            current = current.getCause();
        }
        throw new AssertionError(
                "异常链中未找到包含 [" + expectedMessage + "] 的 IllegalArgumentException", failure);
    }

    @Configuration(proxyBeanMethods = false)
    static class OverrideUnknownCustomizerConfig {
        @Bean
        Jackson2ObjectMapperBuilderCustomizer allowUnknownCustomizer() {
            return builder ->
                    builder.featuresToDisable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        }
    }

    @RestController
    static class DateEndpointController {
        private final AtomicInteger hits = new AtomicInteger();

        @PostMapping("/dates/json")
        DatePayload json(@RequestBody DatePayload payload) {
            hits.incrementAndGet();
            return payload;
        }

        @GetMapping("/dates/query")
        String query(@RequestParam("date") LocalDate date) {
            hits.incrementAndGet();
            return date.toString();
        }

        @GetMapping("/dates/form")
        String form(@ModelAttribute DateForm form) {
            hits.incrementAndGet();
            return form.getDate().toString();
        }
    }

    record DatePayload(LocalDate date, LocalDateTime dateTime) {}

    static class DateForm {
        private LocalDate date;

        public LocalDate getDate() {
            return date;
        }

        public void setDate(LocalDate date) {
            this.date = date;
        }
    }

    record CustomDateDto(@JsonFormat(pattern = "yyyy/MM/dd") LocalDate customDate) {}

    record PlainDto(String name) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record IgnoreUnknownDto(String name) {}
}
