package domainapp.webapp.custom.appspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AppspaceSessionListener_Test {

    @Test
    void keepsSchemaOrderAndNormalisesSpacing() {
        assertEquals("simple, public", AppspaceSessionListener.parseSearchPath("simple,public"));
        assertEquals("simple, public", AppspaceSessionListener.parseSearchPath("  simple ,  public  "));
    }

    @Test
    void acceptsSingleSchemaWithUnderscoresAndDigits() {
        assertEquals("tenant_01", AppspaceSessionListener.parseSearchPath("tenant_01"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Simple",                // upper case is refused
            "simple;drop",           // statement injection
            "simple\"",              // quoted identifier
            "\"simple\"",
            "1simple",               // must start with a letter or underscore
            "simple public",         // space inside a name
            "simple,,public",        // empty entry
            ""                       // empty entry
    })
    void refusesAnythingThatIsNotAPlainIdentifier(String text) {
        assertThrows(IllegalStateException.class, () -> AppspaceSessionListener.parseSearchPath(text));
    }

    @Test
    void acceptsIdentifierOfExactly63Characters() {
        var name = "a".repeat(63);
        assertEquals(name, AppspaceSessionListener.parseSearchPath(name));
    }

    @Test
    void refusesIdentifierLongerThan63Characters() {
        var name = "a".repeat(64); // PostgreSQL truncates longer identifiers, so they are refused
        assertThrows(IllegalStateException.class, () -> AppspaceSessionListener.parseSearchPath(name));
    }
}
