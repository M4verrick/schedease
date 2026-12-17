package app.schedease;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {
    record Notification(long id, String message, Long meetingId, boolean read, Instant createdAt) {}

    private final Db db;

    NotificationController(Db db) {
        this.db = db;
    }

    @GetMapping
    List<Notification> list(@RequestAttribute long userId) {
        return db.jdbc.query("""
                SELECT id, message, meeting_id, is_read, created_at FROM notifications
                WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT 100""",
                (rs, i) -> new Notification(rs.getLong("id"), rs.getString("message"),
                        rs.getObject("meeting_id", Long.class), rs.getBoolean("is_read"), Db.instant(rs, "created_at")),
                userId);
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll(@RequestAttribute long userId) {
        db.jdbc.update("UPDATE notifications SET is_read = true WHERE user_id = ? AND NOT is_read", userId);
    }
}
