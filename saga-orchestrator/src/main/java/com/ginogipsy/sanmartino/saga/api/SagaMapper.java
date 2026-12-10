package com.ginogipsy.sanmartino.saga.api;

import com.ginogipsy.sanmartino.saga.api.generated.model.*;
import com.ginogipsy.sanmartino.saga.domain.ParticipationEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaInstanceEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaStepEntity;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@ApplicationScoped
public class SagaMapper {

    public SagaInstance toApi(SagaInstanceEntity entity) {
        List<SagaStep> steps = entity.getSteps().stream()
                .map(this::toStep)
                .toList();
        List<Participation> participations = entity.getParticipations().stream()
                .map(this::toParticipation)
                .toList();

        SagaInstance dto = new SagaInstance()
                .id(entity.getId())
                .type(entity.getType())
                .status(SagaStatus.fromValue(entity.getStatus().name()))
                .createdEventId(entity.getCreatedEventId())
                .steps(steps)
                .participations(participations)
                .message(entity.getMessage());

        if (entity.getStartedAt() != null) {
            dto.setStartedAt(OffsetDateTime.ofInstant(entity.getStartedAt(), ZoneOffset.UTC));
        }
        if (entity.getFinishedAt() != null) {
            dto.setFinishedAt(OffsetDateTime.ofInstant(entity.getFinishedAt(), ZoneOffset.UTC));
        }
        return dto;
    }

    private SagaStep toStep(SagaStepEntity step) {
        SagaStep dto = new SagaStep()
                .name(step.getName())
                .stepOrder(step.getStepOrder())
                .status(SagaStepStatus.fromValue(step.getStatus().name()))
                .message(step.getMessage());

        if (step.getStartedAt() != null) {
            dto.setStartedAt(OffsetDateTime.ofInstant(step.getStartedAt(), ZoneOffset.UTC));
        }
        if (step.getFinishedAt() != null) {
            dto.setFinishedAt(OffsetDateTime.ofInstant(step.getFinishedAt(), ZoneOffset.UTC));
        }
        return dto;
    }

    private Participation toParticipation(ParticipationEntity entity) {
        return new Participation()
                .eventId(entity.getEventId())
                .standId(entity.getStandId());
    }
}
