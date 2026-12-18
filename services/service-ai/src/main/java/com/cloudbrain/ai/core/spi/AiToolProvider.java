package com.cloudbrain.ai.core.spi;

/**
 * Marker interface for plugin Tool Providers.
 * Teammates add @Component classes implementing this interface inside their exclusive sub-packages
 * (triage / emr / prescription) with Spring AI @Tool methods — auto-discovered with ZERO conflicts.
 */
public interface AiToolProvider {
    String domain();
}
