package domainapp.webapp.integtests;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.context.annotation.PropertySources;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.sudo.SudoService;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.core.config.presets.CausewayPresets;
import org.apache.causeway.core.runtimeservices.CausewayModuleCoreRuntimeServices;
import org.apache.causeway.extensions.secman.encryption.spring.CausewayModuleExtSecmanEncryptionSpring;
import org.apache.causeway.extensions.secman.jpa.CausewayModuleExtSecmanPersistenceJpa;
import org.apache.causeway.persistence.jpa.eclipselink.CausewayModulePersistenceJpaEclipselink;
import org.apache.causeway.security.bypass.CausewayModuleSecurityBypass;
import org.apache.causeway.testing.fixtures.applib.CausewayModuleTestingFixturesApplib;
import org.apache.causeway.testing.integtestsupport.applib.CausewayIntegrationTestAbstract;

import domainapp.modules.simple.SimpleModule;
import domainapp.webapp.application.ApplicationModule;

@SpringBootTest(
    classes = {
            // we use a slightly different configuration compared to the production (AppManifest/webapp)
            WebAppIntegTestAbstract.TestApp.class,
            ApplicationModule.class,
    }
)
@ActiveProfiles("test")
public abstract class WebAppIntegTestAbstract extends CausewayIntegrationTestAbstract {

    /**
     * Runs each test as a user holding Causeway's sudo role ({@link SudoService#ACCESS_ALL_ROLE}).
     * <p>
     * Causeway's {@code AuthorizationManager} skips all authorizors for this role, so the appspace authorizor and
     * Secman are not consulted during the tests.
     */
    @BeforeEach
    void interactAsSudo() {
        interactionService.openInteraction(InteractionContext.ofUserWithSystemDefaults(
                UserMemento.ofNameAndRoles("sudo-test", SudoService.ACCESS_ALL_ROLE)));
    }

    /**
     * Compared to the production app manifest <code>domainapp.webapp.AppManifest</code>,
     * here we exclude any web/UI modules. Security is the production wiring (appspace authorizor and Secman),
     * and tests run as the sudo user above.
     */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableJpaRepositories
    @Import({

        CausewayModuleCoreRuntimeServices.class,
        CausewayModuleSecurityBypass.class,
        CausewayModulePersistenceJpaEclipselink.class,
        CausewayModuleTestingFixturesApplib.class,
        CausewayModuleExtSecmanPersistenceJpa.class,
        CausewayModuleExtSecmanEncryptionSpring.class,

        SimpleModule.class
    })
    @PropertySources({
        @PropertySource(CausewayPresets.H2InMemory_withUniqueSchema),
        @PropertySource(CausewayPresets.UseLog4j2Test),
    })
    public static class TestApp {

    }
}