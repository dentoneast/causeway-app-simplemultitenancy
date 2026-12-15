package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

/**
 * Checks how the real {@code config/application.properties} resolves the Secure cookie flag, including the former
 * key {@code domainapp.cookies.secure} and the {@code DOMAINAPP_COOKIE_SECURE} variable.
 * <p>
 * The session cookie flag comes from {@code server.servlet.session.cookie.secure}, and the Wicket and app cookies from
 * {@code indeftly.appspace.cookies.secure}. Both must agree.
 */
class CookieSecureConfig_Test {

    private static final String SESSION_KEY = "server.servlet.session.cookie.secure";
    private static final String APPSPACE_KEY = "indeftly.appspace.cookies.secure";

    private MockEnvironment env;

    @BeforeEach
    void loadApplicationProperties() throws Exception {
        env = new MockEnvironment();
        var sources = new PropertiesPropertySourceLoader()
                .load("application", new ClassPathResource("config/application.properties"));
        sources.forEach(env.getPropertySources()::addLast);
    }

    private void override(final String name, final String value) {
        env.getPropertySources().addFirst(new MapPropertySource("test-" + name, Map.of(name, value)));
    }

    @Test
    void secureIsOffByDefaultForLocalHttp() {
        assertEquals("false", env.getProperty(APPSPACE_KEY));
        assertEquals("false", env.getProperty(SESSION_KEY));
    }

    @Test
    void newKeyTurnsSecureOnForBothCookieSettings() {
        override(APPSPACE_KEY, "true");
        assertEquals("true", env.getProperty(APPSPACE_KEY));
        assertEquals("true", env.getProperty(SESSION_KEY));
    }

    @Test
    void formerKeyStillTurnsSecureOnForBothCookieSettings() {
        override("domainapp.cookies.secure", "true");
        assertEquals("true", env.getProperty(APPSPACE_KEY));
        assertEquals("true", env.getProperty(SESSION_KEY));
    }

    @Test
    void dockerEnvironmentVariableTurnsSecureOn() {
        override("DOMAINAPP_COOKIE_SECURE", "true");
        assertEquals("true", env.getProperty(APPSPACE_KEY));
        assertEquals("true", env.getProperty(SESSION_KEY));
    }

    @Test
    void newKeyWinsOverFormerKey() {
        override("domainapp.cookies.secure", "true");
        override(APPSPACE_KEY, "false");
        assertEquals("false", env.getProperty(SESSION_KEY));
    }
}
