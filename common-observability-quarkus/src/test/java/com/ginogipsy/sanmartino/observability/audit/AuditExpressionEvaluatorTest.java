package com.ginogipsy.sanmartino.observability.audit;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditExpressionEvaluatorTest {

    @Test
    void evaluatesConcatenationEscapedQuotesAndRecordOrBeanProperties() {
        UUID standId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        UUID eventId = UUID.fromString("99999999-8888-7777-6666-555555555555");
        StandRecord stand = new StandRecord(standId, "Cantina del Borgo", 7);

        Map<String, Object> vars = Map.of(
                "stand", stand,
                "id", standId,
                "eventId", eventId,
                "result", new StandBean(standId, "Cantina del Borgo")
        );

        assertThat(AuditExpressionEvaluator.evaluate(
                "'Creazione cantina: ' + #stand.name + ' (#' + #stand.number + ')'", vars))
                .isEqualTo("Creazione cantina: Cantina del Borgo (#7)");

        assertThat(AuditExpressionEvaluator.evaluate(
                "'Rimozione partecipazione cantina ' + #id + ' dall\\'edizione ' + #eventId", vars))
                .isEqualTo("Rimozione partecipazione cantina " + standId + " dall'edizione " + eventId);

        assertThat(AuditExpressionEvaluator.evaluate("#result?.id?.toString()", vars))
                .isEqualTo(standId.toString());
    }

    @Test
    void evaluatesNullSafeChainsTernaryAndBlocksReflectionGadgets() {
        Map<String, Object> varsWithNull = new HashMap<>();
        varsWithNull.put("result", null);
        varsWithNull.put("stand", new StandRecord(UUID.randomUUID(), "Test", 1));

        assertThat(AuditExpressionEvaluator.evaluate("#result?.id?.toString()", varsWithNull)).isEmpty();
        assertThat(AuditExpressionEvaluator.evaluate("#result != null ? #result.id : null", varsWithNull)).isEmpty();
        assertThat(AuditExpressionEvaluator.evaluate("#stand != null ? #stand.name : 'fallback'", varsWithNull))
                .isEqualTo("Test");
        assertThat(AuditExpressionEvaluator.evaluate("#stand.class", varsWithNull)).isEmpty();
    }

    record StandRecord(UUID id, String name, int number) {
    }

    static class StandBean {
        private final UUID id;
        private final String name;

        StandBean(UUID id, String name) {
            this.id = id;
            this.name = name;
        }

        public UUID getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }
}
