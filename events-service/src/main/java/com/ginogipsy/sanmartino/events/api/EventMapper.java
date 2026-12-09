package com.ginogipsy.sanmartino.events.api;

import com.ginogipsy.sanmartino.events.api.generated.model.*;
import com.ginogipsy.sanmartino.events.domain.EventEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@ApplicationScoped
public class EventMapper {

    private final Clock clock;

    @Inject
    public EventMapper(Clock clock) {
        this.clock = clock;
    }

    public EventEntity fromCreate(EventCreate dto) {
        return new EventEntity(
                null,
                dto.getName(),
                dto.getPlace(),
                dto.getStartDate(),
                dto.getEndDate(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn()
        );
    }

    public EventEntity fromUpdate(EventUpdate dto) {
        return new EventEntity(
                null,
                dto.getName(),
                dto.getPlace(),
                dto.getStartDate(),
                dto.getEndDate(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn()
        );
    }

    public Event toApi(EventEntity entity) {
        LocalizedText description = new LocalizedText()
                .it(entity.getDescriptionIt())
                .en(entity.getDescriptionEn());
        Event event = new Event()
                .id(entity.getId())
                .name(entity.getName())
                .place(entity.getPlace())
                .startDate(entity.getStartDate())
                .endDate(entity.getEndDate())
                .description(description)
                .status(computeStatus(entity));
        if (entity.getCreatedAt() != null) {
            event.setCreatedAt(OffsetDateTime.ofInstant(entity.getCreatedAt(), ZoneOffset.UTC));
        }
        if (entity.getUpdatedAt() != null) {
            event.setUpdatedAt(OffsetDateTime.ofInstant(entity.getUpdatedAt(), ZoneOffset.UTC));
        }
        return event;
    }

    private EventStatus computeStatus(EventEntity entity) {
        LocalDate today = LocalDate.now(clock);
        return entity.getEndDate().isBefore(today) ? EventStatus.PAST : EventStatus.UPCOMING;
    }
}
