package com.ginogipsy.sanmartino.auth.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jspecify.annotations.NonNull;

import java.util.List;

/**
 * Configura Micrometer su Quarkus affinche' esponga su {@code /q/metrics} le stesse
 * convenzioni metriche dei servizi Spring Boot durante la convivenza Strangler Fig:
 * <ul>
 *   <li>Tag comune {@code application=auth-service} (usato dal selettore {@code $service} in Grafana);</li>
 *   <li>Bucket istogramma su {@code http.server.requests} per il calcolo di {@code histogram_quantile(0.95, ...)}.</li>
 * </ul>
 */
@ApplicationScoped
public class MetricsConfig {

    @Produces
    // @Singleton richiesto: le lambda/classi final non sono proxiabili
    @Singleton
    public MeterFilter commonTagsFilter(
            @ConfigProperty(name = "quarkus.application.name", defaultValue = "auth-service") String appName
    ) {
        return MeterFilter.commonTags(List.of(Tag.of("application", appName)));
    }

    @Produces
    // @Singleton richiesto: le lambda/classi final non sono proxiabili
    @Singleton
    public MeterFilter httpRequestsHistogramFilter() {
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.@NonNull Id id, @NonNull DistributionStatisticConfig config) {
                if (id.getName().startsWith("http.server.requests")) {
                    return DistributionStatisticConfig.builder()
                            .percentilesHistogram(true)
                            .build()
                            .merge(config);
                }
                return config;
            }
        };
    }
}
