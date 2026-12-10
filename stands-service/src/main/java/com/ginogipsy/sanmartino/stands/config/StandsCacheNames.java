package com.ginogipsy.sanmartino.stands.config;

/**
 * Nomi canonici delle cache in-memory Caffeine gestite a build-time da {@code quarkus-cache}.
 *
 * <p>I limiti dimensionali ({@code maximum-size}) e il TTL ({@code expire-after-write: 15S})
 * sono dichiarati in {@code application.yaml} sotto {@code quarkus.cache.caffeine.*}.
 */
public final class StandsCacheNames {

    public static final String CACHE_STANDS_LIST = "standsList";
    public static final String CACHE_STAND_DETAIL = "standDetail";
    public static final String CACHE_STAND_QUEUE_SNAPSHOTS = "standQueueSnapshots";
    public static final String CACHE_STAND_ANALYTICS = "standAnalytics";
    public static final String CACHE_STAND_REVIEWS = "standReviews";

    private StandsCacheNames() {
        // utility class
    }
}
