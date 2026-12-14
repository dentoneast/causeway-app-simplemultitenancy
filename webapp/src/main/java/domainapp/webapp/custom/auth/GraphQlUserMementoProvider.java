package domainapp.webapp.custom.auth;

import graphql.execution.ExecutionContext;
import graphql.execution.ExecutionStrategyParameters;

import java.util.UUID;

import org.springframework.stereotype.Component;

import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.viewer.graphql.applib.auth.UserMementoProvider;

import indeftly.appspace.context.AppspaceRequestContext;
import indeftly.appspace.filter.BearerTokenFilter;

/**
 * Supplies the Causeway user for each GraphQL field from the verified identity (plan 4B, step 6).
 * <p>
 * Causeway treats a {@code null} memento as anonymous access. So a field with no verified identity is refused with an
 * error rather than resolved anonymously. Requests without a verified identity never reach this point, because
 * {@link BearerTokenFilter} refuses them first.
 */
@Component
class GraphQlUserMementoProvider implements UserMementoProvider {

    @Override
    public UserMemento userMemento(
            final ExecutionContext executionContext,
            final ExecutionStrategyParameters parameters) {

        var context = executionContext.getGraphQLContext();
        var verifiedUser = context.get(BearerTokenFilter.VERIFIED_USER_ATTR);
        var verifiedAppspace = context.get(BearerTokenFilter.VERIFIED_APPSPACE_ATTR);
        if (verifiedUser instanceof String name && verifiedAppspace instanceof UUID appspaceId) {
            // Bind on this thread: the connection checkout that follows may need the verified appspace,
            // and the request thread's attributes are not guaranteed to be visible here.
            AppspaceRequestContext.bind(appspaceId);
            return UserMemento.ofName(name);
        }
        throw new IllegalStateException("GraphQL request has no verified identity; anonymous access is refused");
    }
}
