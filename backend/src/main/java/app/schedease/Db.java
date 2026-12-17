package app.schedease;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Small shared database helpers: timestamp conversion, membership checks, notifications. */
@Component
class Db {
    final JdbcTemplate jdbc;

    Db(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static OffsetDateTime ts(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    boolean isMember(long teamId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM team_members WHERE team_id = ? AND user_id = ?)",
                Boolean.class, teamId, userId));
    }

    /**
     * The access rule used by every team and meeting endpoint. Outsiders get 404,
     * not 403, so they cannot even learn that the team exists.
     */
    void requireMember(long teamId, long userId) {
        if (!isMember(teamId, userId)) throw ApiException.notFound("Team");
    }

    List<Long> memberIds(long teamId) {
        return jdbc.queryForList("SELECT user_id FROM team_members WHERE team_id = ? ORDER BY user_id", Long.class, teamId);
    }

    void notify(List<Long> userIds, String message, Long meetingId) {
        for (long id : userIds) {
            jdbc.update("INSERT INTO notifications (user_id, message, meeting_id) VALUES (?, ?, ?)", id, message, meetingId);
        }
    }

    String userName(long userId) {
        return jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, userId);
    }
}
