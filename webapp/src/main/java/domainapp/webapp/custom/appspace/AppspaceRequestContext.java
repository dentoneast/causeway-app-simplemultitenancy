package domainapp.webapp.custom.appspace;

import java.util.Optional;
import java.util.UUID;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import domainapp.webapp.custom.auth.BearerTokenFilter;

/**
 * Reads the appspace of the current request. Set only by {@link BearerTokenFilter}, after the token is verified.
 */
public final class AppspaceRequestContext {

    private AppspaceRequestContext() {}

    /**
     * @return the appspace from the verified bearer token of the current request, or empty when there is none
     */
    public static Optional<UUID> verifiedAppspace() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return Optional.empty();
        }
        var value = attributes.getAttribute(BearerTokenFilter.VERIFIED_APPSPACE_ATTR, RequestAttributes.SCOPE_REQUEST);
        return value instanceof UUID uuid ? Optional.of(uuid) : Optional.empty();
    }
}
