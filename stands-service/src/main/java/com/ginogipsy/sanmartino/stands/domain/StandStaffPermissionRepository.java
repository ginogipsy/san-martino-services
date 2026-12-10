package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class StandStaffPermissionRepository implements PanacheRepositoryBase<StandStaffPermissionEntity, UUID> {

    public List<StandStaffPermissionEntity> findAllByStandIdOrderByUsernameAscPermissionAsc(UUID standId) {
        return list(
                "standId",
                Sort.by("username", Sort.Direction.Ascending).and("permission", Sort.Direction.Ascending),
                standId
        );
    }

    public List<StandStaffPermissionEntity> findAllByUsernameIgnoreCase(String username) {
        if (username == null || username.isBlank()) {
            return List.of();
        }
        return list("LOWER(username) = ?1", username.trim().toLowerCase(Locale.ROOT));
    }

    public Optional<StandStaffPermissionEntity> findByStandIdAndUsernameIgnoreCaseAndPermission(
            UUID standId,
            String username,
            StandStaffRole permission
    ) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return find(
                "standId = ?1 AND LOWER(username) = ?2 AND permission = ?3",
                standId,
                username.trim().toLowerCase(Locale.ROOT),
                permission
        ).firstResultOptional();
    }
}
