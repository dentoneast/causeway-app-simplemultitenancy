package domainapp.webapp.quartz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class QuartzModule_Test {

    private static final UUID A = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void blankOrMissingListSchedulesNothing() {
        assertEquals(List.of(), QuartzModule.parseAppspaceIds(""));
        assertEquals(List.of(), QuartzModule.parseAppspaceIds("   "));
        assertEquals(List.of(), QuartzModule.parseAppspaceIds(null));
    }

    @Test
    void parsesTheListInOrderWithoutDuplicates() {
        assertEquals(List.of(A, B), QuartzModule.parseAppspaceIds(A + " , " + B + "," + A + ","));
    }

    @Test
    void anInvalidEntryFailsAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> QuartzModule.parseAppspaceIds("not-a-uuid"));
    }
}
