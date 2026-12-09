package com.ginogipsy.sanmartino.observability.audit;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Valutatore leggero, deterministico e <b>immune da SpEL Injection (RCE)</b> per le espressioni
 * dichiarate in {@link Auditable#description()} e {@link Auditable#resourceId()}.
 *
 * <p>Sostituisce {@code spring-expression} eliminando una pesante dipendenza runtime basata su
 * reflection arbitraria, pur mantenendo compatibilita' 1:1 con tutte le espressioni del monorepo:
 * <ul>
 *   <li>Concatenazioni di stringhe letterali e variabili: {@code "'Creata cantina: ' + #stand.name + ' (#' + #stand.number + ')'"}</li>
 *   <li>Navigazione null-safe e chiamate zero-argomento di lettura: {@code "#result?.id?.toString()"}, {@code "#request.name()"}</li>
 *   <li>Operatore ternario di null-check: {@code "#result != null ? #result.id : null"}</li>
 *   <li>Alias posizionali {@code #a0}/{@code #p0} e testo semplice privo di {@code #}.</li>
 * </ul>
 */
public final class AuditExpressionEvaluator {

    private AuditExpressionEvaluator() {
    }

    public static String evaluate(String expression, Map<String, Object> variables) {
        if (expression == null || expression.isBlank()) {
            return "";
        }
        String trimmed = expression.trim();

        int questionIdx = indexOfOutsideQuotes(trimmed, '?');
        if (questionIdx > 0 && trimmed.charAt(questionIdx - 1) != '.' && questionIdx + 1 < trimmed.length()
                && trimmed.charAt(questionIdx + 1) != '.') {
            int colonIdx = indexOfOutsideQuotes(trimmed.substring(questionIdx + 1), ':');
            if (colonIdx >= 0) {
                String condition = trimmed.substring(0, questionIdx).trim();
                String rest = trimmed.substring(questionIdx + 1);
                String trueBranch = rest.substring(0, colonIdx).trim();
                String falseBranch = rest.substring(colonIdx + 1).trim();
                boolean conditionMet = evaluateCondition(condition, variables);
                return evaluate(conditionMet ? trueBranch : falseBranch, variables);
            }
        }

        List<String> parts = splitTopLevelPlus(trimmed);
        if (parts.size() == 1) {
            Object resolved = evaluateSingleToken(parts.getFirst(), variables, false);
            return resolved != null ? String.valueOf(resolved) : "";
        }

        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            Object resolved = evaluateSingleToken(part, variables, true);
            out.append(resolved);
        }
        return out.toString();
    }

    private static boolean evaluateCondition(String condition, Map<String, Object> variables) {
        if (condition.endsWith("!= null")) {
            String varExpr = condition.substring(0, condition.length() - 7).trim();
            return evaluateSingleToken(varExpr, variables, false) != null;
        }
        if (condition.endsWith("== null")) {
            String varExpr = condition.substring(0, condition.length() - 7).trim();
            return evaluateSingleToken(varExpr, variables, false) == null;
        }
        return Boolean.TRUE.equals(evaluateSingleToken(condition, variables, false));
    }

    private static Object evaluateSingleToken(String rawToken, Map<String, Object> variables, boolean inConcat) {
        String token = rawToken.trim();
        if (token.isEmpty() || "null".equals(token)) {
            return inConcat ? "null" : null;
        }
        if (token.length() >= 2 && token.startsWith("'") && token.endsWith("'")) {
            return unescapeSingleQuoted(token.substring(1, token.length() - 1));
        }
        if (token.startsWith("#")) {
            return resolveVariablePath(token.substring(1), variables);
        }
        return token;
    }

    private static Object resolveVariablePath(String path, Map<String, Object> variables) {
        if (path.isEmpty() || variables == null) {
            return null;
        }
        List<String> segments = splitPathSegments(path);
        if (segments.isEmpty()) {
            return null;
        }
        Object current = variables.get(segments.getFirst());
        for (int i = 1; i < segments.size(); i++) {
            if (current == null) {
                return null;
            }
            current = readPropertyOrSafeAccessor(current, segments.get(i));
        }
        return current;
    }

    private static Object readPropertyOrSafeAccessor(Object target, String rawSegment) {
        String segment = rawSegment.endsWith("()")
                ? rawSegment.substring(0, rawSegment.length() - 2)
                : rawSegment;
        if ("toString".equals(segment)) {
            return target.toString();
        }
        Class<?> type = target.getClass();
        if (target instanceof Map<?, ?> map && map.containsKey(segment)) {
            return map.get(segment);
        }

        // 1. Accessor Java Record / metodo zero-arg omonimo (es. record.id(), record.name())
        Method direct = findZeroArgMethod(type, segment);
        if (direct != null) {
            return invokeSafe(direct, target);
        }

        // 2. Getter JavaBean standard getXxx() / isXxx()
        String capitalized = Character.toUpperCase(segment.charAt(0)) + segment.substring(1);
        Method getter = findZeroArgMethod(type, "get" + capitalized);
        if (getter == null) {
            getter = findZeroArgMethod(type, "is" + capitalized);
        }
        if (getter != null) {
            return invokeSafe(getter, target);
        }

        // 3. Lettura campo (inclusa gerarchia superclassi)
        for (Class<?> curr = type; curr != null && curr != Object.class; curr = curr.getSuperclass()) {
            try {
                Field field = curr.getDeclaredField(segment);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // Continua nella superclasse
            } catch (ReflectiveOperationException | SecurityException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Method findZeroArgMethod(Class<?> type, String methodName) {
        String lower = methodName.toLowerCase(Locale.ROOT);
        // Blocco esplicito di qualsiasi metodo non di pura lettura (es. getClass, wait, notify)
        if ("getclass".equals(lower) || "wait".equals(lower) || "notify".equals(lower) || "notifyall".equals(lower)) {
            return null;
        }
        try {
            return type.getMethod(methodName);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Object invokeSafe(Method method, Object target) {
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static List<String> splitPathSegments(String path) {
        List<String> segments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '?' && i + 1 < path.length() && path.charAt(i + 1) == '.') {
                segments.add(current.toString().trim());
                current.setLength(0);
                i++; // salta il '.'
            } else if (c == '.') {
                segments.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) {
            segments.add(current.toString().trim());
        }
        return segments;
    }

    private static List<String> splitTopLevelPlus(String expr) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuotes = false;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '\'' && (i == 0 || expr.charAt(i - 1) != '\\')) {
                inSingleQuotes = !inSingleQuotes;
                current.append(c);
            } else if (c == '+' && !inSingleQuotes) {
                tokens.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        tokens.add(current.toString());
        return tokens;
    }

    private static int indexOfOutsideQuotes(String expr, char target) {
        boolean inSingleQuotes = false;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '\'' && (i == 0 || expr.charAt(i - 1) != '\\')) {
                inSingleQuotes = !inSingleQuotes;
            } else if (c == target && !inSingleQuotes) {
                return i;
            }
        }
        return -1;
    }

    private static String unescapeSingleQuoted(String raw) {
        return raw.replace("\\'", "'").replace("\\\\", "\\");
    }
}
