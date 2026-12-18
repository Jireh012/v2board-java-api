package com.v2board.api.service.external;

import com.v2board.api.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalSourceGroupTest {

    @Test
    void visibleTo_emptyOrNullAllowsEveryUser() {
        assertTrue(ExternalSourceGroup.visibleTo(null, null));
        assertTrue(ExternalSourceGroup.visibleTo(null, 1));
        assertTrue(ExternalSourceGroup.visibleTo("", 4));
        assertTrue(ExternalSourceGroup.visibleTo("   ", null));
        assertTrue(ExternalSourceGroup.visibleTo("[]", null));
        assertTrue(ExternalSourceGroup.visibleTo("[]", 9));
        assertTrue(ExternalSourceGroup.visibleTo("null", null));
        assertTrue(ExternalSourceGroup.visibleTo("null", 3));
    }

    @Test
    void visibleTo_matchesNumericAndNumericString() {
        assertTrue(ExternalSourceGroup.visibleTo("[1,2]", 1));
        assertTrue(ExternalSourceGroup.visibleTo("[1,2]", 2));
        assertFalse(ExternalSourceGroup.visibleTo("[1,2]", 3));
        assertFalse(ExternalSourceGroup.visibleTo("[1,2]", null));
        assertTrue(ExternalSourceGroup.visibleTo("[\"1\"]", 1));
        assertFalse(ExternalSourceGroup.visibleTo("[\"1\"]", 2));
        assertFalse(ExternalSourceGroup.visibleTo("[\"1\"]", null));
    }

    @Test
    void visibleTo_invalidJsonFailsClosed() {
        assertFalse(ExternalSourceGroup.visibleTo("not-json", 1));
        assertFalse(ExternalSourceGroup.visibleTo("{", null));
        assertFalse(ExternalSourceGroup.visibleTo("{\"a\":1}", 1));
        assertFalse(ExternalSourceGroup.visibleTo("[1,\"x\"]", 1));
        assertFalse(ExternalSourceGroup.visibleTo("[0]", 0));
        assertFalse(ExternalSourceGroup.visibleTo("[-1]", 1));
        assertFalse(ExternalSourceGroup.visibleTo("[1.5]", 1));
    }

    @Test
    void normalizeForSave_emptyBecomesNullAndPositiveIdsAreSorted() {
        assertNull(ExternalSourceGroup.normalizeForSave(null));
        assertNull(ExternalSourceGroup.normalizeForSave(List.of()));
        assertEquals("[1,2]", ExternalSourceGroup.normalizeForSave(List.of(2, 1, 2)));
        assertEquals("[1,2]", ExternalSourceGroup.normalizeForSave(List.of("2", "1")));
        assertEquals("[5]", ExternalSourceGroup.normalizeForSave(List.of(5)));
    }

    @Test
    void normalizeForSave_rejectsNonPositiveIdLists() {
        assertInvalid(Map.of("a", 1));
        assertInvalid("[1,2]");
        assertInvalid(List.of(0));
        assertInvalid(List.of(-1));
        assertInvalid(List.of(1.5d));
        assertInvalid(List.of("01"));
        assertInvalid(List.of("x"));
        assertInvalid(Arrays.asList(1, null));
        assertInvalid(List.of(true));
    }

    @Test
    void toApiList_neverReturnsNull() {
        assertEquals(List.of(), ExternalSourceGroup.toApiList(null));
        assertEquals(List.of(), ExternalSourceGroup.toApiList(""));
        assertEquals(List.of(), ExternalSourceGroup.toApiList("[]"));
        assertEquals(List.of(), ExternalSourceGroup.toApiList("not-json"));
        assertEquals(List.of(1, 2), ExternalSourceGroup.toApiList("[1,2]"));
        assertEquals(List.of(1), ExternalSourceGroup.toApiList("[\"1\"]"));
        assertEquals(List.of(2, 1), ExternalSourceGroup.toApiList("[2,1]"));
    }

    private static void assertInvalid(Object raw) {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> ExternalSourceGroup.normalizeForSave(raw));
        assertEquals(500, ex.getCode());
        assertEquals("权限组参数无效", ex.getMessage());
    }
}
