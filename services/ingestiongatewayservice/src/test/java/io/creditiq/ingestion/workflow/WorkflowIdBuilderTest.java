package io.creditiq.ingestion.workflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowIdBuilderTest {

    private final WorkflowIdBuilder builder = new WorkflowIdBuilder();

    @Test
    void build_returnsSixtyFourCharHexString() {
        String id = builder.build("filenet-main", "FN-DOC-001", "2024-05-31T09:00:00Z");
        assertEquals(64, id.length());
        assertTrue(id.matches("[0-9a-f]{64}"), "Expected lowercase hex: " + id);
    }

    @Test
    void build_isDeterministic() {
        String id1 = builder.build("sys", "ref", "v1");
        String id2 = builder.build("sys", "ref", "v1");
        assertEquals(id1, id2, "Same inputs must always produce the same workflow ID");
    }

    @Test
    void build_differentVersionsProduceDifferentIds() {
        String id1 = builder.build("filenet-main", "FN-DOC-001", "v1");
        String id2 = builder.build("filenet-main", "FN-DOC-001", "v2");
        assertNotEquals(id1, id2, "Different versions must produce different workflow IDs");
    }

    @Test
    void build_differentSourceSystemsProduceDifferentIds() {
        String id1 = builder.build("system-a", "DOC-001", "v1");
        String id2 = builder.build("system-b", "DOC-001", "v1");
        assertNotEquals(id1, id2);
    }

    @Test
    void build_differentSourceRefsProduceDifferentIds() {
        String id1 = builder.build("sys", "ref-a", "v1");
        String id2 = builder.build("sys", "ref-b", "v1");
        assertNotEquals(id1, id2);
    }

    @Test
    void build_colonSeparatorsPreventAmbiguity() {
        // "a:bc" vs "ab:c" must not collide.
        String id1 = builder.build("a", "bc", "v1");
        String id2 = builder.build("ab", "c", "v1");
        assertNotEquals(id1, id2, "Colon separators must prevent prefix-extension collisions");
    }

    @Test
    void build_emptyVersionIsAllowed() {
        assertDoesNotThrow(() -> builder.build("sys", "ref", ""));
    }
}
