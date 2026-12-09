package com.ginogipsy.sanmartino.events.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Repository Panache per {@link EventEntity} basato sul <b>Repository Pattern</b>.
 *
 * <p>Sostituisce i proxy generati a runtime da Spring Data JPA con bytecode generato
 * a build-time da Quarkus Panache e query HQL compatte verificate staticamente.
 */
@ApplicationScoped
public class EventRepository implements PanacheRepositoryBase<EventEntity, UUID> {

    public List<EventEntity> findAllOrdered() {
        return listAll(Sort.by("startDate").descending());
    }

    public List<EventEntity> findUpcoming(LocalDate today) {
        return list("endDate >= ?1 order by startDate asc", today);
    }

    public List<EventEntity> findPast(LocalDate today) {
        return list("endDate < ?1 order by startDate desc", today);
    }
}
