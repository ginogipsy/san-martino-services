package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class UserFavoriteStandRepository implements PanacheRepositoryBase<UserFavoriteStandEntity, UUID> {

    public List<UserFavoriteStandEntity> findAllByUserIdOrderByCreatedAtDesc(String userId) {
        return list("userId", Sort.by("createdAt", Sort.Direction.Descending), userId);
    }

    public Optional<UserFavoriteStandEntity> findByUserIdAndStandId(String userId, UUID standId) {
        return find("userId = ?1 AND standId = ?2", userId, standId).firstResultOptional();
    }

    public void deleteByUserIdAndStandId(String userId, UUID standId) {
        delete("userId = ?1 AND standId = ?2", userId, standId);
    }
}
