package app.schedease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** The caller's own busy times. Nobody else can read these; teammates only see the slots that result. */
@RestController
@RequestMapping("/api/events")
class EventController {
    record NewEvent(@NotBlank @Size(max = 120) String title, @NotNull Instant startsAt, @NotNull Instant endsAt) {}

    record Event(long id, String title, Instant startsAt, Instant endsAt, String source) {}

    static final int MAX_ICS_CHARS = 1_000_000;

    private final Db db;

    EventController(Db db) {
        this.db = db;
    }

    @GetMapping
    List<Event> list(@RequestAttribute long userId) {
        return db.jdbc.query("""
                SELECT id, title, starts_at, ends_at, source FROM busy_events
                WHERE user_id = ? AND ends_at > ? ORDER BY starts_at LIMIT 500""",
                (rs, i) -> new Event(rs.getLong("id"), rs.getString("title"), Db.instant(rs, "starts_at"),
                        Db.instant(rs, "ends_at"), rs.getString("source")),
                userId, Db.ts(Instant.now().minus(1, ChronoUnit.DAYS)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Event add(@RequestAttribute long userId, @Valid @RequestBody NewEvent e) {
        if (!e.endsAt().isAfter(e.startsAt())) throw ApiException.badRequest("End must be after start");
        if (Duration.between(e.startsAt(), e.endsAt()).toDays() > 14) throw ApiException.badRequest("An event can last at most 14 days");
        long id = db.jdbc.queryForObject("""
                INSERT INTO busy_events (user_id, title, starts_at, ends_at, source)
                VALUES (?, ?, ?, ?, 'manual') RETURNING id""",
                Long.class, userId, e.title().trim(), Db.ts(e.startsAt()), Db.ts(e.endsAt()));
        return new Event(id, e.title().trim(), e.startsAt(), e.endsAt(), "manual");
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute long userId, @PathVariable long id) {
        if (db.jdbc.update("DELETE FROM busy_events WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("Event");
        }
    }

    /**
     * Imports a .ics file sent as the raw request body. Importing again replaces the
     * previous import, so re-uploading an updated timetable does not double it up.
     */
    @PostMapping(value = "/import-ics", consumes = {"text/calendar", "text/plain"})
    @Transactional
    Map<String, Integer> importIcs(@RequestAttribute long userId, @RequestBody String body) {
        if (body.length() > MAX_ICS_CHARS) throw ApiException.badRequest("That file is too large (1 MB max)");
        String zone = db.jdbc.queryForObject("SELECT time_zone FROM users WHERE id = ?", String.class, userId);
        List<IcsParser.Event> events = IcsParser.parse(body, ZoneId.of(zone));
        if (events.isEmpty()) throw ApiException.badRequest("No events found in that file");

        db.jdbc.update("DELETE FROM busy_events WHERE user_id = ? AND source = 'ics'", userId);
        Instant cutoff = Instant.now().minus(1, ChronoUnit.DAYS); // past events cannot clash with anything
        int imported = 0;
        for (IcsParser.Event e : events) {
            if (e.end().isBefore(cutoff)) continue;
            db.jdbc.update("INSERT INTO busy_events (user_id, title, starts_at, ends_at, source) VALUES (?, ?, ?, ?, 'ics')",
                    userId, e.title(), Db.ts(e.start()), Db.ts(e.end()));
            imported++;
        }
        return Map.of("imported", imported);
    }
}
