package domainapp.webapp.quartz;

import java.util.Optional;
import java.util.concurrent.Callable;

import jakarta.inject.Inject;

import org.springframework.stereotype.Component;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.iactnlayer.InteractionService;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.applib.services.xactn.TransactionalProcessor;

import lombok.RequiredArgsConstructor;
import domainapp.webapp.custom.auth.JobInteraction;

/**
 * Opens a Causeway interaction for the job user and runs the work in a transaction within it.
 */
@Component
@RequiredArgsConstructor(onConstructor_ = {@Inject})
class CausewayJobInteraction implements JobInteraction {

    private final InteractionService interactionService;
    private final TransactionalProcessor transactionalProcessor;

    @Override
    public <T> Optional<T> callAs(final String username, final Callable<T> work) {
        return interactionService.call(
                        InteractionContext.ofUserWithSystemDefaults(UserMemento.ofName(username)),
                        () -> transactionalProcessor.callWithinCurrentTransactionElseCreateNew(work))
                .ifFailureFail()
                .getValue();
    }
}
