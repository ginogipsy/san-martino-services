package com.ginogipsy.sanmartino.observability;

import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAmount;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Formatta parametri e valori di ritorno per il logging applicativo rispettando tre invarianti:
 * <ol>
 *   <li><b>Zero leak di segreti:</b> maschera per nome parametro/chiave, per annotazione
 *       {@link Masked} e per assegnazione {@code chiave=valore} / JSON nei {@code toString()}.</li>
 *   <li><b>Zero side-effect su JPA/Panache:</b> sulle {@code @Entity} legge il solo campo {@code id}
 *       senza invocare getter ne' iterare collezioni lazy Hibernate.</li>
 *   <li><b>Volume controllato e singola riga:</b> limita profondita', numero elementi e lunghezza
 *       massima, collassando i {@code toString()} multi-riga generati da OpenAPI Generator.</li>
 * </ol>
 */
final class LogValueFormatter {

    static final String MASK = "***";

    private static final String NULL = "null";
    private static final String OPAQUE_SUFFIX = "(...)";
    private static final int MAX_ELEMENTS = 5;
    private static final int MAX_DEPTH = 3;
    private static final String JPA_ENTITY_ANNOTATION = "jakarta.persistence.Entity";
    private static final String ID_FIELD = "id";
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final List<String> sensitiveNames;
    private final Pattern sensitiveAssignment;
    private final int maxLength;

    LogValueFormatter(List<String> sensitiveNames, int maxLength) {
        this.sensitiveNames = sensitiveNames.stream()
                .filter(name -> name != null && !name.isBlank())
                .map(name -> name.trim().toLowerCase(Locale.ROOT))
                .toList();
        this.sensitiveAssignment = buildAssignmentPattern(this.sensitiveNames);
        this.maxLength = maxLength;
    }

    private static String more(int size) {
        return "... +" + (size - MAX_ELEMENTS) + " more";
    }

    private static String opaque(Object value) {
        return value.getClass().getSimpleName() + OPAQUE_SUFFIX;
    }

    private static boolean isScalar(Object value) {
        return value instanceof Number
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof Enum<?>
                || value instanceof UUID
                || value instanceof Temporal
                || value instanceof TemporalAmount
                || value instanceof Date
                || value instanceof URI
                || value instanceof URL
                || value instanceof Path
                || value instanceof Locale
                || value instanceof Currency
                || value instanceof Class<?>;
    }

    private static boolean isJpaEntity(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Annotation annotation : current.getAnnotations()) {
                if (JPA_ENTITY_ANNOTATION.equals(annotation.annotationType().getName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String entityReference(Object entity) {
        return entity.getClass().getSimpleName() + "(id=" + readId(entity) + ")";
    }

    private static Object readId(Object entity) {
        for (Class<?> current = entity.getClass(); current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(ID_FIELD);
                if (Modifier.isStatic(field.getModifiers())) {
                    return null;
                }
                field.setAccessible(true);
                return field.get(entity);
            } catch (NoSuchFieldException ignored) {
                // Il campo id puo' risiedere nella superclasse (es. PanacheEntity / @MappedSuperclass)
            } catch (IllegalAccessException | SecurityException | InaccessibleObjectException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Pattern buildAssignmentPattern(List<String> names) {
        if (names.isEmpty()) {
            return null;
        }
        String alternatives = names.stream().map(Pattern::quote).collect(Collectors.joining("|"));
        return Pattern.compile("([\"']?(?:" + alternatives + ")[\"']?\\s*[=:]\\s*)([^,;)}\\]]+)",
                Pattern.CASE_INSENSITIVE);
    }

    private static String collapseWhitespace(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }

    String format(String parameterName, Object value, boolean masked) {
        if (masked || isSensitiveName(parameterName)) {
            return MASK;
        }
        return format(value);
    }

    String format(Object value) {
        return truncate(maskAssignments(collapseWhitespace(render(value, 0))));
    }

    boolean isSensitiveName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return sensitiveNames.stream().anyMatch(lower::contains);
    }

    private String render(Object value, int depth) {
        if (value == null) {
            return NULL;
        }
        if (value instanceof Optional<?> optional) {
            return optional.map(inner -> render(inner, depth)).orElse("empty");
        }
        if (value instanceof CharSequence || isScalar(value)) {
            return String.valueOf(value);
        }
        if (value instanceof char[] chars) {
            return "char[" + chars.length + "]";
        }
        if (value instanceof byte[] bytes) {
            return "byte[" + bytes.length + "]";
        }
        if (isJpaEntity(value.getClass())) {
            return entityReference(value);
        }
        if (depth >= MAX_DEPTH) {
            return value.getClass().getSimpleName() + OPAQUE_SUFFIX;
        }
        return renderContainer(value, depth);
    }

    private String renderContainer(Object value, int depth) {
        boolean fromJdk = value.getClass().getName().startsWith("java.");
        if (value instanceof Collection<?> collection) {
            return fromJdk ? renderCollection(collection, depth) : opaque(value);
        }
        if (value instanceof Map<?, ?> map) {
            return fromJdk ? renderMap(map, depth) : opaque(value);
        }
        if (value.getClass().isArray()) {
            return renderArray(value, depth);
        }
        return String.valueOf(value);
    }

    private String renderCollection(Collection<?> collection, int depth) {
        int size = collection.size();
        StringJoiner joiner = new StringJoiner(", ", "[", "]");
        int index = 0;
        for (Object element : collection) {
            if (index++ == MAX_ELEMENTS) {
                joiner.add(more(size));
                break;
            }
            joiner.add(render(element, depth + 1));
        }
        return joiner.toString();
    }

    private String renderMap(Map<?, ?> map, int depth) {
        int size = map.size();
        StringJoiner joiner = new StringJoiner(", ", "{", "}");
        int index = 0;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (index++ == MAX_ELEMENTS) {
                joiner.add(more(size));
                break;
            }
            String key = String.valueOf(entry.getKey());
            joiner.add(key + "=" + (isSensitiveName(key) ? MASK : render(entry.getValue(), depth + 1)));
        }
        return joiner.toString();
    }

    private String renderArray(Object array, int depth) {
        int size = Array.getLength(array);
        StringJoiner joiner = new StringJoiner(", ", "[", "]");
        for (int index = 0; index < size; index++) {
            if (index == MAX_ELEMENTS) {
                joiner.add(more(size));
                break;
            }
            joiner.add(render(Array.get(array, index), depth + 1));
        }
        return joiner.toString();
    }

    private String maskAssignments(String text) {
        if (sensitiveAssignment == null || text.isEmpty()) {
            return text;
        }
        return sensitiveAssignment.matcher(text)
                .replaceAll(match -> Matcher.quoteReplacement(match.group(1) + MASK));
    }

    private String truncate(String text) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength) + "...(" + text.length() + " chars)";
    }
}
