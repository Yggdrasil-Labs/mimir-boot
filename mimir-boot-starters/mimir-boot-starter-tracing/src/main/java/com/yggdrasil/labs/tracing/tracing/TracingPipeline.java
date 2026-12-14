package com.yggdrasil.labs.tracing.tracing;

import java.util.Objects;

import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.Tracer;

/** 按 Spring 应用共享选定的 tracer 和观察注册表。 */
public record TracingPipeline(Tracer tracer, ObservationRegistry registry) {
    public TracingPipeline {
        Objects.requireNonNull(tracer, "tracer must not be null");
        Objects.requireNonNull(registry, "registry must not be null");
    }
}
