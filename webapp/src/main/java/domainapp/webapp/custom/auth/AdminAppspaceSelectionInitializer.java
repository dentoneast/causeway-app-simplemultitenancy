package domainapp.webapp.custom.auth;

import indeftly.appspace.access.AppspaceAccessStore;
import org.apache.causeway.applib.services.user.UserService;
import org.apache.causeway.viewer.wicket.model.causeway.WicketApplicationInitializer;
import org.apache.wicket.Application;
import org.apache.wicket.MetaDataKey;
import org.apache.wicket.protocol.http.WebApplication;
import org.springframework.stereotype.Component;

/**
 * Mounts the Admin UI appspace selection page (plan 4B, A2) at {@code /wicket/admin/appspace}. The page reads the
 * store and the user service from the application metadata set here, so it needs no Spring injection of its own.
 */
@Component
class AdminAppspaceSelectionInitializer implements WicketApplicationInitializer {

    /** The collaborators the selection page needs, held as application metadata. */
    record Deps(AppspaceAccessStore store, UserService users) {}

    static final MetaDataKey<Deps> DEPS_KEY = new MetaDataKey<>() {
        private static final long serialVersionUID = 1L;
    };

    private final AppspaceAccessStore store;
    private final UserService users;

    AdminAppspaceSelectionInitializer(final AppspaceAccessStore store, final UserService users) {
        this.store = store;
        this.users = users;
    }

    @Override
    public void init(final WebApplication application) {
        application.setMetaData(DEPS_KEY, new Deps(store, users));
        application.mountPage(AdminAppspaceSelectPage.MOUNT_PATH, AdminAppspaceSelectPage.class);
    }

    static Deps deps() {
        return Application.get().getMetaData(DEPS_KEY);
    }
}
