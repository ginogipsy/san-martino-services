package com.ginogipsy.sanmartino.events.config;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import java.time.Clock;

/**
 * Producer CDI per l'orologio di sistema UTC.
 *
 * <p>Annotato {@link DefaultBean} per consentire l'override deterministico nei test
 * senza modificare il codice di dominio.
 */
@ApplicationScoped
public class ClockConfig {

    @Produces
    @DefaultBean
    @ApplicationScoped
    public Clock clock() {
        return Clock.systemUTC();
    }
}
