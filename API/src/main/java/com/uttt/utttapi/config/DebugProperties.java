package com.uttt.utttapi.config;

import java.util.Arrays;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import lombok.Getter;

@Component
@Getter
public class DebugProperties {

    private final boolean almostWonEnabled;
    private final Environment environment;

    @Autowired
    public DebugProperties(
            @Value("${uttt.debug.almost-won-enabled:false}") boolean almostWonEnabled,
            Environment environment) {
        this.almostWonEnabled = almostWonEnabled;
        this.environment = environment;
    }

    @PostConstruct
    public void validateSafety() {
        if (almostWonEnabled && environment != null
                && Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException(
                    "uttt.debug.almost-won-enabled must never be enabled when the 'prod' Spring profile is active");
        }
    }
}
