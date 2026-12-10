package com.ginogipsy.sanmartino.saga.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.saga.api.generated.SagasApi;
import com.ginogipsy.sanmartino.saga.api.generated.model.CreateEventWithStandsRequest;
import com.ginogipsy.sanmartino.saga.api.generated.model.SagaInstance;
import com.ginogipsy.sanmartino.saga.domain.SagaInstanceEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaStatus;
import com.ginogipsy.sanmartino.saga.service.CreateEventWithStandsOrchestrator;
import com.ginogipsy.sanmartino.saga.service.SagaQueryService;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Logged
@Path("/v1/sagas")
@RunOnVirtualThread
@ApplicationScoped
public class SagasResource implements SagasApi {

    private static final int UNPROCESSABLE_ENTITY = 422;

    private final CreateEventWithStandsOrchestrator orchestrator;
    private final SagaQueryService queryService;
    private final SagaMapper mapper;

    public SagasResource(
            CreateEventWithStandsOrchestrator orchestrator,
            SagaQueryService queryService,
            SagaMapper mapper
    ) {
        this.orchestrator = orchestrator;
        this.queryService = queryService;
        this.mapper = mapper;
    }

    @Override
    public Response startCreateEventWithStands(@Valid @NotNull CreateEventWithStandsRequest body) {
        if (body.getEvent() == null || body.getEvent().getDescription() == null) {
            throw new IllegalArgumentException("Event details and localized description are required");
        }
        CreateEventWithStandsOrchestrator.Request req = new CreateEventWithStandsOrchestrator.Request(
                body.getEvent().getName(),
                body.getEvent().getPlace(),
                body.getEvent().getStartDate(),
                body.getEvent().getEndDate(),
                body.getEvent().getDescription().getIt(),
                body.getEvent().getDescription().getEn(),
                body.getStandIds()
        );
        SagaInstanceEntity result = orchestrator.execute(req);
        SagaInstance dto = mapper.toApi(result);
        int status = result.getStatus() == SagaStatus.COMPLETED
                ? Response.Status.OK.getStatusCode()
                : UNPROCESSABLE_ENTITY;
        return Response.status(status).entity(dto).build();
    }

    @Override
    public Response getSaga(UUID id) {
        return Response.ok(mapper.toApi(queryService.findById(id))).build();
    }

    @Override
    public Response listSagas() {
        List<SagaInstance> sagas = queryService.findAll().stream()
                .map(mapper::toApi)
                .toList();
        return Response.ok(sagas).build();
    }
}
