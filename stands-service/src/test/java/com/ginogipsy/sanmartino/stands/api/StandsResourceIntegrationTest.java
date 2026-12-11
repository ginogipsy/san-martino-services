package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.security.KeycloakRoleAugmentor;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class StandsResourceIntegrationTest {

    private static final String EVENT_2026_ID = "11111111-1111-1111-1111-000000002026";
    private static final String EVENT_2014_ID = "11111111-1111-1111-1111-000000002014";
    private static final String UNKNOWN_UUID = "99999999-9999-9999-9999-999999999999";

    @TestHTTPResource
    URI baseUri;

    @Test
    void listSearchAndMultiEditionProjection_returnsFlywaySeededStands() {
        given()
                .header("X-Correlation-Id", "corr-stands-001")
                .when()
                .get("/v1/stands")
                .then()
                .statusCode(200)
                .header("X-Correlation-Id", equalTo("corr-stands-001"))
                .contentType(ContentType.JSON)
                .body("size()", greaterThanOrEqualTo(5))
                .body("eventId", everyItem(equalTo(EVENT_2026_ID)));

        // Edizione storica 2014: le 4 cantine fondatrici (Tobia è entrata nel 2016)
        given()
                .queryParam("eventId", EVENT_2014_ID)
                .when()
                .get("/v1/stands")
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("size()", equalTo(4));

        // Ricerca intelligente con tolleranza typo (Damerau-Levenshtein) + analytics
        given()
                .queryParam("q", "castange")
                .when()
                .get("/v1/stands/search")
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("size()", greaterThanOrEqualTo(1));

        given()
                .when()
                .get("/v1/stands/" + UNKNOWN_UUID)
                .then()
                .statusCode(404)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(404))
                .body("title", equalTo("Stand not found"));
    }

    @Test
    void createStand_withoutAuthentication_returns401ProblemJson() {
        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "number": 91,
                          "name": "Cantina Anonima",
                          "description": { "it": "IT", "en": "EN" },
                          "firstParticipationYear": 2026,
                          "latitude": 41.5822,
                          "longitude": 13.5775
                        }
                        """)
                .when()
                .post("/v1/stands")
                .then()
                .statusCode(401)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(401));
    }

    @Test
    @TestSecurity(user = "visitatore", roles = "ROLE_USER")
    void createStand_withInsufficientRole_returns403ProblemJson() {
        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "number": 92,
                          "name": "Cantina Non Autorizzata",
                          "description": { "it": "IT", "en": "EN" },
                          "firstParticipationYear": 2026,
                          "latitude": 41.5822,
                          "longitude": 13.5775
                        }
                        """)
                .when()
                .post("/v1/stands")
                .then()
                .statusCode(403)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(403));
    }

    @Test
    @TestSecurity(user = "owner.arce", roles = "stand_owner", augmentors = KeycloakRoleAugmentor.class)
    void fullStandMenuOwnerFavoritesAndAnalyticsLifecycle_withNormalizedKeycloakRole() {
        String standId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "number": 88,
                          "name": "Cantina Quarkus Test",
                          "description": { "it": "Cucina tradizionale ciociara", "en": "Traditional Ciociaria cuisine" },
                          "firstParticipationYear": 2020,
                          "latitude": 41.5825,
                          "longitude": 13.5779
                        }
                        """)
                .when()
                .post("/v1/stands")
                .then()
                .statusCode(201)
                .header("Location", containsString("/v1/stands/"))
                .body("number", equalTo(88))
                .body("name", equalTo("Cantina Quarkus Test"))
                .extract()
                .path("id");

        String itemId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "Fettuccine ai funghi porcini",
                          "description": { "it": "Pasta tirata a mano", "en": "Handmade pasta" },
                          "availablePlates": 35,
                          "kind": "FOOD",
                          "keywords": ["pasta", "porcini"]
                        }
                        """)
                .when()
                .post("/v1/stands/" + standId + "/menu-items")
                .then()
                .statusCode(201)
                .body("name", equalTo("Fettuccine ai funghi porcini"))
                .body("availablePlates", equalTo(35))
                .extract()
                .path("id");

        String ownerId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "firstName": "Mario",
                          "lastName": "Rossi",
                          "email": "mario.rossi@sanmartino.it",
                          "phone": "+393331234567",
                          "role": "PRIMARY"
                        }
                        """)
                .when()
                .post("/v1/stands/" + standId + "/owners")
                .then()
                .statusCode(201)
                .body("email", equalTo("mario.rossi@sanmartino.it"))
                .extract()
                .path("id");

        // Preferiti utente autenticato (idempotente)
        given()
                .when()
                .put("/v1/stands/favorites/" + standId)
                .then()
                .statusCode(204);

        given()
                .when()
                .get("/v1/stands/favorites")
                .then()
                .statusCode(200)
                .body("$", hasItem(standId));

        given()
                .when()
                .delete("/v1/stands/favorites/" + standId)
                .then()
                .statusCode(204);

        // Analytics click + summary
        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "standId": "%s",
                          "menuItemId": "%s",
                          "interactionType": "MENU_ITEM_CLICK",
                          "searchQuery": "porcini"
                        }
                        """.formatted(standId, itemId))
                .when()
                .post("/v1/stands/analytics/interactions")
                .then()
                .statusCode(204);

        given()
                .queryParam("limit", 5)
                .when()
                .get("/v1/stands/analytics/summary")
                .then()
                .statusCode(200)
                .body("totalInteractions", greaterThanOrEqualTo(1));

        // Cleanup risorse create
        given().when().delete("/v1/stands/" + standId + "/owners/" + ownerId).then().statusCode(204);
        given().when().delete("/v1/stands/" + standId + "/menu-items/" + itemId).then().statusCode(204);
        given().when().delete("/v1/stands/" + standId).then().statusCode(204);
    }

    @Test
    @TestSecurity(user = "moderatore", roles = "ROLE_MODERATOR")
    void createAndModerateReview_updatesStatusToApproved() {
        String firstStandId = given()
                .when()
                .get("/v1/stands")
                .then()
                .statusCode(200)
                .extract()
                .path("[0].id");

        String reviewId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "targetType": "STAND",
                          "targetId": "%s",
                          "rating": 5,
                          "comment": "Atmosfera fantastica nel centro storico di Arce!"
                        }
                        """.formatted(firstStandId))
                .when()
                .post("/v1/stands/reviews")
                .then()
                .statusCode(201)
                .body("status", equalTo("PENDING"))
                .extract()
                .path("id");

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "status": "APPROVED",
                          "moderationNote": "Approvata"
                        }
                        """)
                .when()
                .put("/v1/stands/reviews/" + reviewId + "/moderation")
                .then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("moderatedBy", equalTo("moderatore"));
    }

    @Test
    void keypadState_rejectsForgedUnsignedJwtAndInvalidDeviceToken() {
        String firstStandId = given()
                .when()
                .get("/v1/stands")
                .then()
                .statusCode(200)
                .extract()
                .path("[0].id");

        // Costruisce un JWT non firmato con ruolo ROLE_ADMIN nel payload Base64:
        // nella versione legacy veniva decodificato senza verifica firma; ora DEVE essere respinto.
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"attacker\",\"realm_access\":{\"roles\":[\"ROLE_ADMIN\"]}}"
                        .getBytes(StandardCharsets.UTF_8));
        String forgedToken = header + "." + payload + ".forged-signature";

        int forgedJwtStatus = given()
                .header("Authorization", "Bearer " + forgedToken)
                .when()
                .get("/v1/stands/" + firstStandId + "/keypad/state")
                .then()
                .extract()
                .statusCode();
        assertThat(forgedJwtStatus).isIn(401, 403);

        given()
                .header("X-Device-Token", "ESP32-CANTINA-FORGED-TOKEN")
                .when()
                .get("/v1/stands/" + firstStandId + "/keypad/state")
                .then()
                .statusCode(403)
                .contentType(containsString("application/problem+json"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ROLE_ADMIN")
    void keypadConcurrentVirtualThreads_serializesOrdersWithoutOversellingOrDuplicateNumbers() throws Exception {
        // 1. Crea una cantina dedicata al test di concorrenza con 8 porzioni disponibili sullo Slot 1
        String standId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "number": 97,
                          "name": "Cantina Stress Test ESP32",
                          "description": { "it": "Test concorrenza Virtual Threads", "en": "Virtual Threads concurrency test" },
                          "firstParticipationYear": 2026,
                          "latitude": 41.5820,
                          "longitude": 13.5770
                        }
                        """)
                .when()
                .post("/v1/stands")
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        String dishId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "Gnocchi al ragù di cinghiale",
                          "description": { "it": "Solo 8 porzioni rimaste", "en": "Only 8 portions left" },
                          "availablePlates": 8,
                          "kind": "FOOD",
                          "keywords": ["gnocchi", "cinghiale"]
                        }
                        """)
                .when()
                .post("/v1/stands/" + standId + "/menu-items")
                .then()
                .statusCode(201)
                .extract()
                .path("id");

        String deviceToken = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "slots": [
                            { "slotNumber": 1, "menuItemId": "%s" }
                          ],
                          "regenerateDeviceToken": true
                        }
                        """.formatted(dishId))
                .when()
                .put("/v1/stands/" + standId + "/keypad/slots")
                .then()
                .statusCode(200)
                .body("deviceToken", startsWith("ESP32-CANTINA-97-"))
                .extract()
                .path("deviceToken");

        // 2. Lancia 12 richieste HTTP concorrenti su Virtual Threads usando solo X-Device-Token (come 12 click rapidi ESP32/Web)
        int concurrentRequests = 12;
        CountDownLatch readyLatch = new CountDownLatch(concurrentRequests);
        CountDownLatch startGun = new CountDownLatch(1);
        URI orderUri = baseUri.resolve("/v1/stands/" + standId + "/keypad/orders");
        String orderPayload = """
                {
                  "items": [
                    { "slotNumber": 1, "quantity": 1 }
                  ]
                }
                """;

        List<Integer> statusCodes = new ArrayList<>();
        try (HttpClient httpClient = HttpClient.newHttpClient();
             ExecutorService vthreadPool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < concurrentRequests; i++) {
                futures.add(vthreadPool.submit(() -> {
                    readyLatch.countDown();
                    boolean started = startGun.await(10, TimeUnit.SECONDS);
                    if (!started) {
                        throw new IllegalStateException("Timeout avvio stress test");
                    }
                    HttpRequest req = HttpRequest.newBuilder(orderUri)
                            .header("Content-Type", "application/json")
                            .header("X-Device-Token", deviceToken)
                            .POST(HttpRequest.BodyPublishers.ofString(orderPayload))
                            .build();
                    HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                    return resp.statusCode();
                }));
            }

            assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
            startGun.countDown();

            for (Future<Integer> future : futures) {
                statusCodes.add(future.get(20, TimeUnit.SECONDS));
            }
        }

        // Esattamente 8 ordini devono andare a buon fine (201) e 4 devono fallire con 400 (Porzioni insufficienti)
        long createdCount = statusCodes.stream().filter(code -> code == 201).count();
        long rejectedCount = statusCodes.stream().filter(code -> code == 400).count();
        assertThat(createdCount).isEqualTo(8L);
        assertThat(rejectedCount).isEqualTo(4L);

        // 3. Verifica integrità totale dello stato sul DB PostgreSQL:
        //    availablePlates == 0, nextOrderNumber == 9, numeri ordine sequenziali univoci 1..8!
        List<Integer> issuedNumbers = given()
                .header("X-Device-Token", deviceToken)
                .queryParam("station", "CASHIER")
                .when()
                .get("/v1/stands/" + standId + "/keypad/state")
                .then()
                .statusCode(200)
                .body("activeOrdersCount", equalTo(8))
                .body("nextOrderNumber", equalTo(9))
                .body("slots[0].availablePlates", equalTo(0))
                .body("slots[0].pendingToCookCount", equalTo(8))
                .body("lastCashierSeenAt", notNullValue())
                .extract()
                .path("activeOrders.orderNumber");

        assertThat(issuedNumbers).containsExactly(1, 2, 3, 4, 5, 6, 7, 8);

        // 4. ESP32 Cucina cucina 1 porzione e ESP32 Consegna la consegna -> Ordine #1 DELIVERED, passa a Ordine #2
        given()
                .header("X-Device-Token", deviceToken)
                .contentType(ContentType.JSON)
                .body("{\"slotNumber\": 1, \"quantity\": 1}")
                .when()
                .post("/v1/stands/" + standId + "/keypad/kitchen/press")
                .then()
                .statusCode(200)
                .body("slots[0].pendingToCookCount", equalTo(7));

        given()
                .header("X-Device-Token", deviceToken)
                .contentType(ContentType.JSON)
                .body("{\"slotNumber\": 1, \"quantity\": 1}")
                .when()
                .post("/v1/stands/" + standId + "/keypad/delivery/press")
                .then()
                .statusCode(200)
                .body("lastDeliveredOrderNumber", equalTo(1))
                .body("currentDeliveryOrderNumber", equalTo(2))
                .body("activeOrdersCount", equalTo(7));

        // Cleanup
        given().when().delete("/v1/stands/" + UUID.fromString(standId)).then().statusCode(204);
    }

    @Test
    void healthPrometheusAndPublicConfigEndpoints_areUp() {
        given().when().get("/q/health/live").then().statusCode(200).body("status", equalTo("UP"));
        given().when().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"));
        given().when().get("/q/metrics").then().statusCode(200).body(containsString("stands-service"));
        given().when().get("/v1/stands/public-config").then().statusCode(200).body("googleMapsApiKey", notNullValue());
    }
}
