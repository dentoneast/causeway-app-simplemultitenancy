package domainapp.webapp.custom.auth;

import indeftly.appspace.access.AppspaceAccessStore;
import org.apache.causeway.applib.Identifier;
import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.core.security.authorization.Authorizor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import indeftly.appspace.access.AppspaceAccessGate;
import indeftly.appspace.access.AppspaceAccessStore.AppspaceAccess;
import indeftly.appspace.context.AppspaceRequestContext;
import indeftly.appspace.filter.BearerTokenFilter;

/**
 * Appspace check on each action (plan 4B, step 5).
 * <p>
 * Causeway calls one authorizor for every member. This class is selected by {@link AppspaceAuthorizorConfig}, and it
 * returns the AND of two checks:
 * <ol>
 *   <li>Secman's authorizor ({@code AuthorizorSecman}, the {@code Secman} qualifier) allows the member. Secman rules
 *       are not copied here;</li>
 *   <li>when an appspace is bound to the current work, the user has a membership in it. The binding is the verified
 *       {@code appspace_id}, set by {@link BearerTokenFilter}. The membership lookup goes to the database on every
 *       check, so a removed membership takes effect on the next action.</li>
 * </ol>
 * When no appspace is bound, only Secman's check applies. The only work without a binding is internal (the Quartz
 * {@code SampleJob} as {@code sven}, and the Admin UI, which is a separate internal deployment). A client request
 * always carries a verified binding, because {@link BearerTokenFilter} refuses every client request without a valid
 * token before Causeway runs.
 * <p>
 * Appspace status and grace period are not checked here; {@link AppspaceAccessGate} checks them on every request.
 * Appspace roles (identity section, step 7) are not built, so no role is checked.
 * <p>
 * A failure to read the membership propagates. Causeway then does not grant the member, so the check fails closed.
 */
@Component
class AppspaceAuthorizor implements Authorizor {

    private final AppspaceAccessStore store;
    private final Authorizor secman;

    AppspaceAuthorizor(final AppspaceAccessStore store, final @Qualifier("Secman") Authorizor secman) {
        this.store = store;
        this.secman = secman;
    }

    @Override
    public boolean isVisible(final InteractionContext authentication, final Identifier identifier) {
        return secman.isVisible(authentication, identifier) && appspaceGrants(authentication);
    }

    @Override
    public boolean isUsable(final InteractionContext authentication, final Identifier identifier) {
        return secman.isUsable(authentication, identifier) && appspaceGrants(authentication);
    }

    /** @return true when no appspace is bound, or the user has a membership in the bound appspace */
    boolean appspaceGrants(final InteractionContext authentication) {
        var bound = AppspaceRequestContext.verifiedAppspace();
        if (bound.isEmpty()) {
            return true;
        }
        if (authentication == null || authentication.getUser() == null) {
            return false;
        }
        return store.lookup(authentication.getUser().name(), bound.get())
                .map(AppspaceAccess::member)
                .orElse(false);
    }
}
