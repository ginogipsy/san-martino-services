package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.AnalyticsApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.StandAnalyticsSummary;
import com.ginogipsy.sanmartino.stands.api.generated.model.StandInteractionCreate;
import com.ginogipsy.sanmartino.stands.domain.StandInteractionType;
import com.ginogipsy.sanmartino.stands.service.StandService;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

@Logged
@Path("/v1/stands/analytics")
@ApplicationScoped
@RunOnVirtualThread
public class AnalyticsResource implements AnalyticsApi {

    private final StandService service;
    private final StandMapper mapper;

    @Inject
    public AnalyticsResource(StandService service, StandMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Response recordInteraction(StandInteractionCreate standInteractionCreate) {
        StandInteractionType domainType = StandInteractionType.valueOf(
                standInteractionCreate.getInteractionType().name()
        );
        service.recordInteraction(
                standInteractionCreate.getStandId(),
                standInteractionCreate.getMenuItemId(),
                domainType,
                standInteractionCreate.getSearchQuery()
        );
        return Response.noContent().build();
    }

    @Override
    public Response getAnalyticsSummary(Integer limit) {
        int resolvedLimit = limit != null ? limit : 10;
        StandAnalyticsSummary summary = mapper.toAnalyticsSummary(service.getAnalyticsSummary(resolvedLimit));
        return Response.ok(summary).build();
    }
}
