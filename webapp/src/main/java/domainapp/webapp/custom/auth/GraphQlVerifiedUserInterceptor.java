package domainapp.webapp.custom.auth;

import indeftly.appspace.filter.BearerTokenFilter;
import java.util.UUID;

import reactor.core.publisher.Mono;

import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;

/**
 * Copies the identity verified by {@link BearerTokenFilter} into the GraphQL execution context (plan 4B, step 6).
 * <p>
 * The context travels with the execution, so {@code CausewayGraphQlUserMementoProvider} can read it on any thread.
 * The attribute is read here, on the request thread, from the servlet request attributes.
 */
@Component
class GraphQlVerifiedUserInterceptor implements WebGraphQlInterceptor {

    @Override
    public Mono<WebGraphQlResponse> intercept(final WebGraphQlRequest request, final Chain chain) {
        var verifiedUser = request.getAttributes().get(BearerTokenFilter.VERIFIED_USER_ATTR);
        var verifiedAppspace = request.getAttributes().get(BearerTokenFilter.VERIFIED_APPSPACE_ATTR);
        if (verifiedUser instanceof String name && verifiedAppspace instanceof UUID appspaceId) {
            request.configureExecutionInput((input, builder) -> builder
                    .graphQLContext(context -> context
                            .put(BearerTokenFilter.VERIFIED_USER_ATTR, name)
                            .put(BearerTokenFilter.VERIFIED_APPSPACE_ATTR, appspaceId))
                    .build());
        }
        return chain.next(request);
    }
}
