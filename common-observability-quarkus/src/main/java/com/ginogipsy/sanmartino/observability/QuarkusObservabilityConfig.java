package com.ginogipsy.sanmartino.observability;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.time.Duration;
import java.util.List;

/**
 * Configurazione tipizzata build-time ({@link ConfigMapping}) dell'osservabilita' applicativa
 * Quarkus, allineata 1:1 al namespace {@code sanmartino.observability} usato dai servizi Spring Boot
 * durante la migrazione Strangler Fig.
 */
@ConfigMapping(prefix = "sanmartino.observability")
public interface QuarkusObservabilityConfig {

    @WithDefault("true")
    boolean enabled();

    Logging logging();

    Correlation correlation();

    Audit audit();

    Tracing tracing();

    interface Logging {

        @WithDefault("true")
        boolean enabled();

        @WithDefault("true")
        boolean logArguments();

        @WithDefault("true")
        boolean logReturnValue();

        @WithDefault("300")
        int maxValueLength();

        @WithDefault("1s")
        Duration slowThreshold();

        @WithDefault("NotFoundException,InvalidCredentialsException,ConflictException,ViolationException,IllegalArgumentException,BadRequestException,ForbiddenException,NotAuthorizedException")
        List<String> expectedExceptionSuffixes();

        @WithDefault("password,passwd,secret,token,credential,credentials,authorization,apikey,api-key,privatekey,pin,otp")
        List<String> sensitiveNames();
    }

    interface Correlation {

        @WithDefault("true")
        boolean enabled();

        @WithDefault("X-Correlation-Id")
        String headerName();

        @WithDefault("correlationId")
        String mdcKey();
    }

    interface Audit {

        @WithDefault("true")
        boolean enabled();

        @WithDefault("sanmartino.audit.events")
        String topic();
    }

    interface Tracing {

        @WithDefault("true")
        boolean enabled();

        @WithDefault("X-Trace-Id")
        String responseHeaderName();
    }
}
