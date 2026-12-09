package com.ginogipsy.sanmartino.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;

/**
 * Uniforma le metriche Micrometer esposte su {@code /q/metrics} da tutti i microservizi Quarkus
 * alle dashboard Grafana dell'ecosistema:
 * <ul>
 *   <li>Tag comune {@code application=<quarkus.application.name>} (compatibile con la variabile {@code $service});</li>
 *   <li>Bucket istogramma su {@code http.server.requests} per il calcolo dei percentili {@code p95}/{@code p99}.</li>
 * </ul>
 */
@ApplicationScoped
public class ObservabilityMetricsConfig {

    @Produces
    @Singleton
    public MeterFilter commonApplicationTagFilter(
            @ConfigProperty(name = "quarkus.application.name", defaultValue = "unknown-service") String appName
    ) {
        return MeterFilter.commonTags(List.of(Tag.of("application", appName)));
    }

    @Produces
    @Singleton
    public MeterFilter httpServerRequestsHistogramFilter() {
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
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
