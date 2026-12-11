package domainapp.webapp.custom.restapi;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.iactnlayer.InteractionService;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.applib.services.xactn.TransactionalProcessor;

import lombok.RequiredArgsConstructor;

import domainapp.modules.simple.dom.so.SimpleObject;
import domainapp.modules.simple.dom.so.SimpleObjects;
import domainapp.webapp.custom.auth.BearerTokenFilter;

@RestController
@RequiredArgsConstructor(onConstructor_ = {@Inject})
class CustomController {

    private final InteractionService interactionService;
    private final TransactionalProcessor transactionalProcessor;
    private final SimpleObjects simpleObjects;

    /**
     * Runs as the verified user of the bearer token. The filter has already refused requests without one, so the
     * 401 below is a second guard. The appspace is the verified one, through the connection context.
     */
    @GetMapping("/custom/simpleObjects")
    ResponseEntity<List<SimpleObject>> all(final HttpServletRequest request) {
        var username = BearerTokenFilter.verifiedUser(request);
        if (username.isEmpty()) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(call(username.get(), simpleObjects::listAll)
                .orElse(Collections.<SimpleObject>emptyList()));
    }

    private <T> Optional<T> call(
            final String username,
            final Callable<T> callable) {

        return interactionService.call(
                    InteractionContext.ofUserWithSystemDefaults(UserMemento.ofName(username)),
                    () -> transactionalProcessor.callWithinCurrentTransactionElseCreateNew(callable)
                )
                .ifFailureFail()
                .getValue();
    }

}
