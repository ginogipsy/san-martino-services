package com.ginogipsy.sanmartino.audit.api;

import com.ginogipsy.sanmartino.audit.api.generated.AuditLogsApi;
import com.ginogipsy.sanmartino.audit.api.generated.model.AuditLogPage;
import com.ginogipsy.sanmartino.audit.service.AuditLogService;
import com.ginogipsy.sanmartino.audit.service.AuditLogService.PageResult;
import com.ginogipsy.sanmartino.observability.Logged;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;

/**
 * Risorsa REST API-First (contratto {@code api/audit-api.yaml}) per la consultazione paginata
 * degli audit log di business, riservata agli amministratori ({@code ROLE_ADMIN}).
 */
@Path("/v1/audit-logs")
@Logged
@ApplicationScoped
@RunOnVirtualThread
@RolesAllowed("ROLE_ADMIN")
public class AuditLogResource implements AuditLogsApi {

    private AuditLogService service;
    private AuditLogMapper mapper;

    AuditLogResource() {
        // Costruttore package-private richiesto dai client proxy ArC @ApplicationScoped
    }

    @Inject
    public AuditLogResource(AuditLogService service, AuditLogMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Response getAuditLogs(
            String serviceId,
            String action,
            String userId,
            String resourceId,
            OffsetDateTime from,
            OffsetDateTime to,
            Integer page,
            Integer size,
            String sort
    ) {
        PageResult result = service.search(
                serviceId,
                action,
                userId,
                resourceId,
                from != null ? from.toInstant() : null,
                to != null ? to.toInstant() : null,
                page,
                size,
                sort
        );

        AuditLogPage responsePage = new AuditLogPage()
                .content(result.items().stream().map(mapper::toModel).toList())
                .totalElements(result.totalElements())
                .totalPages(result.totalPages())
                .size(result.size())
                .number(result.number());

        return Response.ok(responsePage).build();
    }

    @Override
    public Response getAuditLogById(String id) {
        return Response.ok(mapper.toModel(service.getById(id))).build();
    }
}
