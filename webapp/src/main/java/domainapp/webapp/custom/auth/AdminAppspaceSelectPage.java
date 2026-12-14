package domainapp.webapp.custom.auth;

import indeftly.appspace.admin.AdminAppspaceSelection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.apache.causeway.applib.services.user.UserService;
import org.apache.wicket.markup.html.WebPage;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.form.Button;
import org.apache.wicket.markup.html.form.DropDownChoice;
import org.apache.wicket.markup.html.form.Form;
import org.apache.wicket.markup.html.form.IChoiceRenderer;
import org.apache.wicket.model.Model;
import org.apache.wicket.request.cycle.RequestCycle;

import indeftly.appspace.access.AppspaceAccessStore.AppspaceChoice;
import indeftly.appspace.admin.AdminAppspaceSelection.Selected;
import indeftly.appspace.context.AppspaceRequestContext;
import indeftly.appspace.filter.AdminAppspaceFilter;

/**
 * Lets an operator select the appspace for the Admin UI session, from their own memberships (plan 4B, A2).
 * <p>
 * The selection is stored as the raw {@link HttpSession} attribute {@link AdminAppspaceSelection#SESSION_ATTRIBUTE},
 * which is where {@link AppspaceRequestContext} and {@link AdminAppspaceFilter} read it. Each choice is checked again
 * by {@link AdminAppspaceSelection#select}, so a value posted by the client is never trusted.
 * <p>
 * The page holds no store or service reference, so it stays serializable in the Wicket page store.
 */
public class AdminAppspaceSelectPage extends WebPage {

    private static final long serialVersionUID = 1L;

    static final String MOUNT_PATH = "admin/appspace";

    private final Model<UUID> chosen = new Model<>();
    private final Model<String> current = new Model<>("");
    private final Model<String> message = new Model<>("");
    private final ArrayList<UUID> choiceIds = new ArrayList<>();
    private final HashMap<UUID, String> labels = new HashMap<>();

    public AdminAppspaceSelectPage() {
        var deps = AdminAppspaceSelectionInitializer.deps();
        var username = deps.users().currentUserNameElseNobody();

        var signedIn = !UserService.NOBODY.equals(username);
        var choices = signedIn ? deps.store().memberships(username) : List.<AppspaceChoice>of();
        for (AppspaceChoice choice : choices) {
            choiceIds.add(choice.appspaceId());
            labels.put(choice.appspaceId(), choice.slug() + " (" + choice.status() + ")");
        }
        if (!signedIn) {
            message.setObject("Sign in to select an appspace.");
        } else if (choiceIds.isEmpty()) {
            message.setObject("You are not a member of any appspace.");
        }
        current.setObject(describeCurrent());

        var form = new Form<Void>("form");
        form.add(new DropDownChoice<UUID>("appspace", chosen, choiceIds, renderer()));
        form.add(new Button("select") {
            private static final long serialVersionUID = 1L;

            @Override
            public void onSubmit() {
                onSelect();
            }
        });
        form.add(new Button("clear") {
            private static final long serialVersionUID = 1L;

            @Override
            public void onSubmit() {
                onClear();
            }
        });
        add(form);
        add(new Label("current", current));
        add(new Label("message", message));
    }

    private IChoiceRenderer<UUID> renderer() {
        return new IChoiceRenderer<>() {
            private static final long serialVersionUID = 1L;

            @Override
            public Object getDisplayValue(final UUID appspaceId) {
                return labels.get(appspaceId);
            }

            @Override
            public String getIdValue(final UUID appspaceId, final int index) {
                return appspaceId.toString();
            }
        };
    }

    private void onSelect() {
        var appspaceId = chosen.getObject();
        if (appspaceId == null) {
            message.setObject("Choose an appspace.");
            return;
        }
        var deps = AdminAppspaceSelectionInitializer.deps();
        var username = deps.users().currentUserNameElseNobody();
        var selected = AdminAppspaceSelection.select(deps.store(), username, appspaceId);
        if (selected.isEmpty()) {
            message.setObject("You cannot select that appspace.");
            current.setObject(describeCurrent());
            return;
        }
        session().setAttribute(AdminAppspaceSelection.SESSION_ATTRIBUTE, selected.get());
        message.setObject("Selected " + labels.get(appspaceId) + ".");
        current.setObject(describeCurrent());
    }

    private void onClear() {
        session().removeAttribute(AdminAppspaceSelection.SESSION_ATTRIBUTE);
        message.setObject("Selection cleared.");
        current.setObject(describeCurrent());
    }

    private String describeCurrent() {
        var value = session().getAttribute(AdminAppspaceSelection.SESSION_ATTRIBUTE);
        if (value instanceof Selected selected) {
            return labels.getOrDefault(selected.appspaceId(), selected.appspaceId().toString());
        }
        return "none";
    }

    private static HttpSession session() {
        return ((HttpServletRequest) RequestCycle.get().getRequest().getContainerRequest()).getSession(true);
    }
}
