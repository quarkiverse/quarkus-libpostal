package io.quarkiverse.libpostal.rest;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import io.quarkiverse.libpostal.LibPostal;

@Readiness
@ApplicationScoped
public class LibPostalHealthCheck implements HealthCheck {

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder builder = HealthCheckResponse.named("libpostal");
        try {
            // Quick parse to verify libpostal is functional
            var result = LibPostal.parseAddress("123 Main St");
            if (result != null && !result.isEmpty()) {
                builder.up().withData("status", "operational");
            } else {
                builder.down().withData("status", "parse returned empty result");
            }
        } catch (Exception e) {
            builder.down().withData("error", e.getMessage());
        }
        return builder.build();
    }
}
