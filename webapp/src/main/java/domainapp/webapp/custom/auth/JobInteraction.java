package domainapp.webapp.custom.auth;

import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Runs work in an interaction opened for a named user. Implemented in the Quartz package over Causeway's
 * {@code InteractionService}, so that {@link AppspaceJobRunner} can be tested without Causeway.
 */
public interface JobInteraction {

    <T> Optional<T> callAs(String username, Callable<T> work);
}
