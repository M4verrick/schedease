package app.schedease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@RestController
@RequestMapping("/api")
class MeetingController {
    record CreateRequest(@NotBlank @Size(max = 100) String title,
                         @NotNull LocalDate firstDay, @NotNull LocalDate lastDay,
                         @NotNull LocalTime dayStart, @NotNull LocalTime dayEnd,
                         @NotBlank String timeZone, boolean weekdaysOnly,
                         @Min(15) @Max(480) int durationMinutes,
                         @Min(1) @Max(15) int repeatWeeks) {}

    record VoteRequest(@NotNull @Size(max = 50) List<@NotNull Long> slotIds) {}

    record Slot(long id, Instant startsAt, Instant endsAt, int votes, boolean mine) {}

    record Member(long id, String name, boolean responded) {}

    record Detail(long id, long teamId, String teamName, String title, String status, long organiserId,
                  LocalDate firstDay, LocalDate lastDay, LocalTime dayStart, LocalTime dayEnd, String timeZone,
                  boolean weekdaysOnly, int durationMinutes, int repeatWeeks, Instant startsAt, Instant endsAt,
                  List<Slot> slots, List<Member> members) {}

    private final MeetingService meetings;
    private final Db db;

    MeetingController(MeetingService meetings, Db db) {
        this.meetings = meetings;
        this.db = db;
    }

    @GetMapping("/meetings")
    List<MeetingService.Summary> mine(@RequestAttribute long userId) {
        return meetings.summaries(userId, null);
    }

    @PostMapping("/teams/{teamId}/meetings")
    @ResponseStatus(HttpStatus.CREATED)
    Detail create(@PathVariable long teamId, @RequestAttribute long userId, @Valid @RequestBody CreateRequest r) {
        long id = meetings.create(teamId, userId, new MeetingService.NewMeeting(r.title(), r.firstDay(), r.lastDay(),
                r.dayStart(), r.dayEnd(), r.timeZone(), r.weekdaysOnly(), r.durationMinutes(), r.repeatWeeks()));
        return detail(id, userId);
    }

    @GetMapping("/meetings/{id}")
    Detail detail(@PathVariable long id, @RequestAttribute long userId) {
        MeetingService.Meeting m = meetings.get(id, userId);
        String teamName = db.jdbc.queryForObject("SELECT name FROM teams WHERE id = ?", String.class, m.teamId());
        List<Slot> slots = db.jdbc.query("""
                SELECT s.id, s.starts_at, s.ends_at, count(v.user_id) AS votes, bool_or(v.user_id = ?) AS mine
                FROM meeting_slots s LEFT JOIN votes v ON v.slot_id = s.id
                WHERE s.meeting_id = ? GROUP BY s.id ORDER BY s.id""",
                (rs, i) -> new Slot(rs.getLong("id"), Db.instant(rs, "starts_at"), Db.instant(rs, "ends_at"),
                        rs.getInt("votes"), rs.getBoolean("mine")),
                userId, id);
        List<Member> members = db.jdbc.query("""
                SELECT u.id, u.name, EXISTS (SELECT 1 FROM meeting_responses r
                    WHERE r.meeting_id = ? AND r.user_id = u.id) AS responded
                FROM users u JOIN team_members t ON t.user_id = u.id
                WHERE t.team_id = ? ORDER BY t.joined_at""",
                (rs, i) -> new Member(rs.getLong("id"), rs.getString("name"), rs.getBoolean("responded")),
                id, m.teamId());
        return new Detail(m.id(), m.teamId(), teamName, m.title(), m.status(), m.createdBy(), m.firstDay(),
                m.lastDay(), m.dayStart(), m.dayEnd(), m.timeZone(), m.weekdaysOnly(), m.durationMinutes(),
                m.repeatWeeks(), m.startsAt(), m.endsAt(), slots, members);
    }

    @PutMapping("/meetings/{id}/vote")
    Detail vote(@PathVariable long id, @RequestAttribute long userId, @Valid @RequestBody VoteRequest r) {
        meetings.vote(id, userId, r.slotIds());
        return detail(id, userId);
    }

    @PostMapping("/meetings/{id}/close")
    Detail close(@PathVariable long id, @RequestAttribute long userId) {
        meetings.closeVoting(id, userId);
        return detail(id, userId);
    }

    @PostMapping("/meetings/{id}/cant-attend")
    Detail cantAttend(@PathVariable long id, @RequestAttribute long userId) {
        meetings.cannotAttend(id, userId);
        return detail(id, userId);
    }

    @DeleteMapping("/meetings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id, @RequestAttribute long userId) {
        meetings.delete(id, userId);
    }
}
