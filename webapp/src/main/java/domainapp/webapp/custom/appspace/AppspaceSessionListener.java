package domainapp.webapp.custom.appspace;

import indeftly.appspace.context.AppspaceRequestContext;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.eclipse.persistence.internal.databaseaccess.Accessor;
import org.eclipse.persistence.sessions.SessionEvent;
import org.eclipse.persistence.sessions.SessionEventAdapter;

/**
 * Sets the per-request database context on each connection EclipseLink takes from the pool:
 * <ul>
 *   <li>{@code app.current_appspace}, read by the row-level security policies on {@code simple.*} tables;</li>
 *   <li>{@code search_path}, from {@code eclipselink.appspace.search-path} (static default, configurable).</li>
 * </ul>
 * The appspace is the one verified in the bearer token of the current request. A request without a
 * verified token (Wicket UI, GraphQL, background jobs) uses {@code eclipselink.appspace.default-id}.
 * <p>
 * Values are set with {@code set_config(..., false)} when a connection is acquired and reset when it is released,
 * so they cover the whole checkout, including autocommit reads that EclipseLink runs outside a transaction.
 * A {@code SET LOCAL} inside each transaction would not reach those reads.
 * <p>
 * Registered only by the POSTGRESQL profile ({@code eclipselink.session-event-listener}).
 * <p>
 * Not built: a schema per appspace. Every entity still has {@code @Table(schema = "simple")}, so changing
 * {@code search_path} does not move any table. See the plan, section "Making the schema dynamic".
 */
public class AppspaceSessionListener extends SessionEventAdapter {

    public static final String DEFAULT_APPSPACE_PROPERTY = "eclipselink.appspace.default-id";
    public static final String SEARCH_PATH_PROPERTY = "eclipselink.appspace.search-path";

    static final String APPSPACE_SETTING = "app.current_appspace";

    private static final Logger log = LoggerFactory.getLogger(AppspaceSessionListener.class);
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    @Override
    public void postAcquireConnection(final SessionEvent event) {
        apply(event);
    }

    @Override
    public void postAcquireExclusiveConnection(final SessionEvent event) {
        apply(event);
    }

    @Override
    public void preReleaseConnection(final SessionEvent event) {
        reset(event);
    }

    @Override
    public void preReleaseExclusiveConnection(final SessionEvent event) {
        reset(event);
    }

    private void apply(final SessionEvent event) {
        var connection = connection(event);
        var appspace = AppspaceRequestContext.verifiedAppspace().orElseGet(() -> defaultAppspace(event));
        var searchPath = searchPath(event);
        try (var statement = connection.prepareStatement(
                "SELECT set_config(?, ?, false), set_config('search_path', ?, false)")) {
            statement.setString(1, APPSPACE_SETTING);
            statement.setString(2, appspace.toString());
            statement.setString(3, searchPath);
            statement.execute();
        } catch (SQLException e) {
            // Fail closed: without the appspace setting the policies return no rows, so the operation must not proceed
            throw new IllegalStateException("could not set the appspace context on the connection", e);
        }
    }

    private void reset(final SessionEvent event) {
        try (var statement = connection(event).createStatement()) {
            statement.execute("SELECT set_config('" + APPSPACE_SETTING + "', '', false)");
            statement.execute("RESET search_path");
        } catch (SQLException e) {
            // The next acquire sets both values again, so a failed reset must not block the release
            log.warn("could not reset the appspace context on release: {}", e.getMessage());
        }
    }

    private static Connection connection(final SessionEvent event) {
        return ((Accessor) event.getResult()).getConnection();
    }

    private static UUID defaultAppspace(final SessionEvent event) {
        var value = event.getSession().getProperty(DEFAULT_APPSPACE_PROPERTY);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException(DEFAULT_APPSPACE_PROPERTY + " is not set");
        }
        return UUID.fromString(text.trim());
    }

    /**
     * @return the search path, validated as a list of plain lower-case identifiers
     */
    static String searchPath(final SessionEvent event) {
        var value = event.getSession().getProperty(SEARCH_PATH_PROPERTY);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException(SEARCH_PATH_PROPERTY + " is not set");
        }
        return parseSearchPath(text);
    }

    /**
     * @param text comma-separated schema names, for example {@code simple, public}
     * @return the schema names joined for {@code search_path}
     * @throws IllegalStateException if any name is not a plain lower-case identifier
     */
    static String parseSearchPath(final String text) {
        List<String> schemas = new ArrayList<>();
        for (var part : text.split(",")) {
            var schema = part.trim();
            if (!IDENTIFIER.matcher(schema).matches()) {
                throw new IllegalStateException(SEARCH_PATH_PROPERTY + " has an invalid schema name: " + schema);
            }
            schemas.add(schema);
        }
        return String.join(", ", schemas);
    }
}
