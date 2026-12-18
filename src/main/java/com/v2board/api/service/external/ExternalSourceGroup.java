package com.v2board.api.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.v2board.api.common.BusinessException;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * Permission groups stored on a third-party subscribe source.
 * An empty or null list means every available user can see the source.
 * A non-empty list is visible only when the user's single group id is included.
 */
public final class ExternalSourceGroup {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ExternalSourceGroup() {
    }

    /**
     * @return true when the source has no restriction, or the user's group is listed.
     *         Corrupt JSON fails closed so a broken restriction cannot leak nodes.
     */
    public static boolean visibleTo(String groupIdJson, Integer userGroupId) {
        List<Integer> ids = parseStored(groupIdJson);
        if (ids == null) {
            return false;
        }
        if (ids.isEmpty()) {
            return true;
        }
        return userGroupId != null && ids.contains(userGroupId);
    }

    /**
     * Normalize an admin save payload. Null, missing, or {@code []} becomes SQL null.
     * Positive ids are stored as a deduped ascending JSON array, e.g. {@code [1,2]}.
     */
    public static String normalizeForSave(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Collection<?> values)) {
            throw invalid();
        }
        if (values.isEmpty()) {
            return null;
        }
        TreeSet<Integer> ids = new TreeSet<>();
        for (Object value : values) {
            Integer id = positiveFromRaw(value);
            if (id == null) {
                throw invalid();
            }
            ids.add(id);
        }
        try {
            return MAPPER.writeValueAsString(new ArrayList<>(ids));
        } catch (Exception e) {
            throw invalid();
        }
    }

    /**
     * Fetch payload. Never null: unconfigured or unreadable JSON becomes an empty list.
     */
    public static List<Integer> toApiList(String json) {
        List<Integer> parsed = parseStored(json);
        if (parsed == null || parsed.isEmpty()) {
            return List.of();
        }
        return List.copyOf(parsed);
    }

    /**
     * @return empty list when unrestricted; {@code null} when the stored JSON is not a positive-id list
     */
    private static List<Integer> parseStored(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        final JsonNode root;
        try {
            root = MAPPER.readTree(json.trim());
        } catch (Exception e) {
            return null;
        }
        if (root == null || root.isNull()) {
            return List.of();
        }
        if (!root.isArray()) {
            return null;
        }
        if (root.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = new ArrayList<>(root.size());
        for (JsonNode element : root) {
            Integer id = positiveInt(element);
            if (id == null) {
                return null;
            }
            ids.add(id);
        }
        return ids;
    }

    private static Integer positiveInt(JsonNode element) {
        if (element == null || element.isNull()) {
            return null;
        }
        if (element.isIntegralNumber()) {
            try {
                long value = element.longValue();
                if (value < 1 || value > Integer.MAX_VALUE) {
                    return null;
                }
                return (int) value;
            } catch (Exception e) {
                return null;
            }
        }
        if (element.isTextual()) {
            return positiveFromText(element.asText());
        }
        return null;
    }

    private static Integer positiveFromRaw(Object value) {
        if (value instanceof String text) {
            return positiveFromText(text);
        }
        if (value instanceof Number number) {
            try {
                BigDecimal decimal = new BigDecimal(number.toString());
                BigDecimal stripped = decimal.stripTrailingZeros();
                if (stripped.scale() > 0) {
                    return null;
                }
                BigInteger integer = stripped.toBigIntegerExact();
                if (integer.signum() <= 0 || integer.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
                    return null;
                }
                return integer.intValue();
            } catch (NumberFormatException | ArithmeticException e) {
                return null;
            }
        }
        return null;
    }

    private static Integer positiveFromText(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (!text.matches("[1-9]\\d*")) {
            return null;
        }
        try {
            long value = Long.parseLong(text);
            if (value < 1 || value > Integer.MAX_VALUE) {
                return null;
            }
            return (int) value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(500, "权限组参数无效");
    }
}
