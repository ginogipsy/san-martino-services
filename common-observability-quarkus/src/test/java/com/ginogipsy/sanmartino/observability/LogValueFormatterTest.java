package com.ginogipsy.sanmartino.observability;

import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class LogValueFormatterTest {

    private final LogValueFormatter formatter = new LogValueFormatter(
            List.of("password", "secret", "token", "apikey"),
            80
    );

    @Test
    void masksSensitiveNamesExplicitMaskedAndInlineAssignments() {
        assertThat(formatter.format("userPassword", "s3cr3t", false)).isEqualTo("***");
        assertThat(formatter.format("plainArg", "s3cr3t", true)).isEqualTo("***");
        assertThat(formatter.format(Map.of("username", "mario", "accessToken", "jwt-123")))
                .contains("username=mario")
                .contains("accessToken=***")
                .doesNotContain("jwt-123");
        assertThat(formatter.format("LoginRequest(\n  username=mario,\n  password=supersecret\n)"))
                .isEqualTo("LoginRequest( username=mario, password=***)");
    }

    @Test
    void formatsJpaEntityByIdWithoutCallingToStringAndSkipsNonJdkCollections() {
        UUID id = UUID.fromString("11111111-2222-3333-4444-555555555555");
        assertThat(formatter.format(new SampleEntity(id)))
                .isEqualTo("SampleEntity(id=11111111-2222-3333-4444-555555555555)");
        assertThat(formatter.format(new ExplodingLazyBag()))
                .isEqualTo("ExplodingLazyBag(...)");
    }

    @Test
    void handlesOptionalCollectionLimitsAndTruncation() {
        assertThat(formatter.format(Optional.empty())).isEqualTo("empty");
        assertThat(formatter.format(List.of(1, 2, 3, 4, 5, 6, 7)))
                .isEqualTo("[1, 2, 3, 4, 5, ... +2 more]");

        String longText = "a".repeat(120);
        assertThat(formatter.format(longText))
                .startsWith("a".repeat(80))
                .endsWith("...(120 chars)");
    }

    @Entity
    static class SampleEntity {
        @SuppressWarnings("unused")
        private final UUID id;

        SampleEntity(UUID id) {
            this.id = id;
        }

        @Override
        public String toString() {
            throw new AssertionError("Entity.toString() non deve mai essere invocato dal logger");
        }
    }

    static final class ExplodingLazyBag extends AbstractList<String> {
        @Override
        public String get(int index) {
            throw new AssertionError("Lazy collection non deve essere letta");
        }

        @Override
        public int size() {
            throw new AssertionError("Lazy collection size() non deve essere invocato");
        }
    }
}
