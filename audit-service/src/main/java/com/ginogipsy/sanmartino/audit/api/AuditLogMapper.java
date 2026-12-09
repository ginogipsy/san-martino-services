package com.ginogipsy.sanmartino.audit.api;

import com.ginogipsy.sanmartino.audit.api.generated.model.AuditLog;
import com.ginogipsy.sanmartino.audit.entity.AuditLogEntity;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.ZoneOffset;
import java.util.LinkedHashMap;

@ApplicationScoped
public class AuditLogMapper {

    public AuditLog toModel(AuditLogEntity entity) {
        return new AuditLog()
                .id(entity.getId())
                .serviceId(entity.getServiceId())
                .action(entity.getAction())
                .userId(entity.getUserId())
                .username(entity.getUsername())
                .resourceId(entity.getResourceId())
                .description(entity.getDescription())
                .correlationId(entity.getCorrelationId())
                .timestamp(entity.getTimestamp() != null ? entity.getTimestamp().atOffset(ZoneOffset.UTC) : null)
                .metadata(entity.getMetadata() != null ? new LinkedHashMap<>(entity.getMetadata()) : null);
    }
}
