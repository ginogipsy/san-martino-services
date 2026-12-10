package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.ReviewsApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.*;
import com.ginogipsy.sanmartino.stands.domain.FestivalReviewEntity;
import com.ginogipsy.sanmartino.stands.service.StandService;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@Logged
@Path("/v1/stands/reviews")
@ApplicationScoped
@RunOnVirtualThread
public class ReviewsResource implements ReviewsApi {

    private final StandService service;
    private final StandMapper mapper;

    @Inject
    public ReviewsResource(StandService service, StandMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Response listReviews(ReviewTargetType targetType, UUID targetId, ReviewStatus status) {
        com.ginogipsy.sanmartino.stands.domain.ReviewTargetType domainType = targetType == null
                ? null
                : com.ginogipsy.sanmartino.stands.domain.ReviewTargetType.valueOf(targetType.name());
        com.ginogipsy.sanmartino.stands.domain.ReviewStatus domainStatus = status == null
                ? null
                : com.ginogipsy.sanmartino.stands.domain.ReviewStatus.valueOf(status.name());

        List<FestivalReview> reviews = service.listReviews(domainType, targetId, domainStatus).stream()
                .map(mapper::toReview)
                .toList();
        return Response.ok(reviews).build();
    }

    @Override
    public Response createReview(FestivalReviewCreate festivalReviewCreate) {
        com.ginogipsy.sanmartino.stands.domain.ReviewTargetType domainType =
                com.ginogipsy.sanmartino.stands.domain.ReviewTargetType.valueOf(festivalReviewCreate.getTargetType().name());
        FestivalReviewEntity saved = service.createReview(
                domainType,
                festivalReviewCreate.getTargetId(),
                festivalReviewCreate.getStandId(),
                festivalReviewCreate.getTargetName(),
                festivalReviewCreate.getAuthorUsername(),
                festivalReviewCreate.getRating(),
                festivalReviewCreate.getComment()
        );
        return Response.created(URI.create("/v1/stands/reviews/" + saved.getId()))
                .entity(mapper.toReview(saved))
                .build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_MODERATOR"})
    public Response moderateReview(UUID reviewId, FestivalReviewModeration festivalReviewModeration) {
        com.ginogipsy.sanmartino.stands.domain.ReviewStatus newStatus =
                com.ginogipsy.sanmartino.stands.domain.ReviewStatus.valueOf(festivalReviewModeration.getStatus().name());
        FestivalReviewEntity saved = service.moderateReview(
                reviewId,
                newStatus,
                festivalReviewModeration.getModerationNote()
        );
        return Response.ok(mapper.toReview(saved)).build();
    }
}
