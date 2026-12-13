package domainapp.webapp.custom.appspace;

import java.util.Optional;
import java.util.UUID;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import domainapp.webapp.custom.auth.AdminAppspaceSelection;
import domainapp.webapp.custom.auth.AdminAppspaceSelection.Selected;
import domainapp.webapp.custom.auth.BearerTokenFilter;

/**
 * Reads the appspace of the current work. Set only after the bearer token is verified and the access gate grants it.
 * <p>
 * Two sources, in this order:
 * <ol>
 *   <li>a thread binding, set by {@link #bind(UUID)}. GraphQL field resolution can run on a thread without request
 *       attributes, so its user memento provider binds the appspace on the thread that opens the interaction.
 *       {@link BearerTokenFilter} binds the verified appspace after it verifies the token, and clears the binding at the
 *       start and in a {@code finally} around the chain, so it never outlives the request;</li>
 *   <li>the request attribute published by {@link BearerTokenFilter}.</li>
 * </ol>
 */
public final class AppspaceRequestContext {

    private static final ThreadLocal<UUID> BOUND = new ThreadLocal<>();

    private AppspaceRequestContext() {}

    /** Binds the verified appspace to the current thread, replacing any earlier binding. */
    public static void bind(final UUID appspaceId) {
        BOUND.set(appspaceId);
    }

    /** Removes the thread binding. Called by {@link BearerTokenFilter} at the start of every request. */
    public static void clear() {
        BOUND.remove();
    }

    /**
     * @return the appspace from the verified bearer token of the current work, or empty when there is none
     */
    public static Optional<UUID> verifiedAppspace() {
        var bound = BOUND.get();
        if (bound != null) {
            return Optional.of(bound);
        }
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return Optional.empty();
        }
        var value = attributes.getAttribute(BearerTokenFilter.VERIFIED_APPSPACE_ATTR, RequestAttributes.SCOPE_REQUEST);
        if (value instanceof UUID uuid) {
            return Optional.of(uuid);
        }
        // Admin UI (plan 4B, A2): the selection is in the Wicket session and is re-checked by AdminAppspaceFilter.
        var selected = attributes.getAttribute(
                AdminAppspaceSelection.SESSION_ATTRIBUTE,
                RequestAttributes.SCOPE_SESSION);
        return selected instanceof Selected s
                ? Optional.of(s.appspaceId())
                : Optional.empty();
    }
}
