package domainapp.webapp.custom.auth;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL implementation of {@link AppspaceAccessStore}, over the runtime datasource.
 * Membership and audit access go through the SECURITY DEFINER functions in {@code appspaces_control}.
 */
@Component
class JdbcAppspaceAccessStore implements AppspaceAccessStore {

    private final JdbcTemplate jdbc;

    JdbcAppspaceAccessStore(final DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public boolean isUnlockedUser(final String username) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM causewayextsecman.applicationuser"
                        + " WHERE username = ? AND status = 'UNLOCKED')",
                Boolean.class,
                username));
    }

    @Override
    public Optional<AppspaceAccess> lookup(final String username, final UUID appspaceId) {
        final ResultSetExtractor<Optional<AppspaceAccess>> firstRow = rs -> {
            if (!rs.next()) {
                return Optional.empty();
            }
            final OffsetDateTime validUntil = rs.getObject("valid_until", OffsetDateTime.class);
            return Optional.of(new AppspaceAccess(
                    rs.getBoolean("is_member"),
                    rs.getString("appspace_status"),
                    validUntil == null ? null : validUntil.toInstant(),
                    rs.getInt("grace_days")));
        };
        return jdbc.query(
                "SELECT is_member, appspace_status, valid_until, grace_days"
                        + " FROM appspaces_control.func_check_access(?, ?)",
                firstRow,
                username,
                appspaceId);
    }

    @Override
    public List<AppspaceChoice> memberships(final String username) {
        return jdbc.query(
                "SELECT appspace_id, slug, status FROM appspaces_control.func_list_memberships(?)",
                (rs, rowNum) -> new AppspaceChoice(
                        rs.getObject("appspace_id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("status")),
                username);
    }

    @Override
    public void record(final AuditEntry entry) {
        // SELECT of a void function returns one empty row, so execute() is used rather than update().
        jdbc.execute(
                "SELECT appspaces_control.func_record_access(?, ?, ?, ?, ?, ?, ?)",
                (PreparedStatementCallback<Boolean>) ps -> {
                    ps.setString(1, entry.username());
                    ps.setObject(2, entry.appspaceId());
                    ps.setString(3, entry.requestedPath());
                    ps.setString(4, entry.outcome().name());
                    ps.setString(5, entry.reason());
                    ps.setString(6, entry.appspaceStatus());
                    ps.setString(7, entry.clientAddress());
                    return ps.execute();
                });
    }
}
