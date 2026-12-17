package app.schedease;

import app.schedease.SlotFinder.Interval;
import app.schedease.SlotFinder.Rules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Meeting life cycle:
 *
 *   create ──► VOTING ──(everyone has responded, or organiser closes)──► CONFIRMED
 *                 │                                                          │
 *                 └──(nobody picked any slot)──► NO_COMMON_TIME              │
 *                                                                            │
 *   VOTING ◄──(a member can no longer attend: next best slots proposed)──────┘
 *
 * Finalising rule: the slot with the most votes that is still free for everyone wins; a tie
 * goes to the earlier slot. Slots are checked again here because a member may have become
 * busy, or the time may have passed, since they were suggested. If every picked slot is gone,
 * new ones are proposed and voting starts again.
 * Every change to a meeting first locks its row (SELECT ... FOR UPDATE), so two
 * people acting at the same moment are handled one after the other and can never
 * confirm two different slots.
 */
@Service
class MeetingService {
    static final int CANDIDATES = 8;
    static final int MAX_WINDOW_DAYS = 62;

    record NewMeeting(String title, LocalDate firstDay, LocalDate lastDay, LocalTime dayStart, LocalTime dayEnd,
                      String timeZone, boolean weekdaysOnly, int durationMinutes, int repeatWeeks) {}

    record Meeting(long id, long teamId, String title, long createdBy, LocalDate firstDay, LocalDate lastDay,
                   LocalTime dayStart, LocalTime dayEnd, String timeZone, boolean weekdaysOnly,
                   int durationMinutes, int repeatWeeks, String status, Instant startsAt, Instant endsAt) {

        Rules rules() {
            return new Rules(firstDay, lastDay, dayStart, dayEnd, ZoneId.of(timeZone), weekdaysOnly,
                    Duration.ofMinutes(durationMinutes), repeatWeeks);
        }
    }

    record Summary(long id, long teamId, String teamName, String title, String status, Instant startsAt,
                   Instant endsAt, int repeatWeeks, String timeZone, boolean awaitingMyVote,
                   int responded, int members) {}

    private final Db db;

    MeetingService(Db db) {
        this.db = db;
    }

    // ---- creating -------------------------------------------------------------------------

    @Transactional
    long create(long teamId, long userId, NewMeeting m) {
        db.requireMember(teamId, userId);
        String zone = AuthController.validZone(m.timeZone());
        if (m.lastDay().isBefore(m.firstDay())) throw ApiException.badRequest("The last day must not be before the first day");
        if (m.firstDay().plusDays(MAX_WINDOW_DAYS).isBefore(m.lastDay())) throw ApiException.badRequest("Pick a window of at most " + MAX_WINDOW_DAYS + " days");
        if (!m.dayEnd().isAfter(m.dayStart())) throw ApiException.badRequest("Daily end time must be after the start time");
        if (m.lastDay().isBefore(LocalDate.now(ZoneId.of(zone)))) throw ApiException.badRequest("The window is in the past");

        long id = db.jdbc.queryForObject("""
                INSERT INTO meetings (team_id, title, created_by, first_day, last_day, day_start, day_end, time_zone,
                                      weekdays_only, duration_minutes, repeat_weeks, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'VOTING') RETURNING id""",
                Long.class, teamId, m.title().trim(), userId, m.firstDay(), m.lastDay(), m.dayStart(), m.dayEnd(),
                zone, m.weekdaysOnly(), m.durationMinutes(), m.repeatWeeks());

        List<Interval> slots = findSlots(load(id));
        if (slots.isEmpty()) {
            // Throwing rolls the insert back: no half-made meeting is left behind.
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "No time in that window works for everyone. Try more days, wider hours or a shorter meeting.");
        }
        saveSlots(id, slots);
        List<Long> others = db.memberIds(teamId).stream().filter(x -> x != userId).toList();
        db.notify(others, db.userName(userId) + " wants to meet: " + m.title().trim() + ". Pick the times you can make.", id);
        return id;
    }

    // ---- voting ---------------------------------------------------------------------------

    /** Replaces the caller's choices. The last member to respond triggers the finalising rule. */
    @Transactional
    void vote(long meetingId, long userId, List<Long> slotIds) {
        Meeting m = lockForUpdate(meetingId, userId);
        if (!m.status().equals("VOTING")) throw ApiException.conflict("Voting for this meeting has closed");

        List<Long> valid = db.jdbc.queryForList("SELECT id FROM meeting_slots WHERE meeting_id = ?", Long.class, meetingId);
        if (!valid.containsAll(slotIds)) throw ApiException.badRequest("One of those slots is not part of this meeting");

        db.jdbc.update("DELETE FROM votes WHERE user_id = ? AND slot_id IN (SELECT id FROM meeting_slots WHERE meeting_id = ?)",
                userId, meetingId);
        for (long slotId : slotIds.stream().distinct().toList()) {
            db.jdbc.update("INSERT INTO votes (slot_id, user_id) VALUES (?, ?)", slotId, userId);
        }
        db.jdbc.update("""
                INSERT INTO meeting_responses (meeting_id, user_id) VALUES (?, ?)
                ON CONFLICT (meeting_id, user_id) DO UPDATE SET responded_at = now()""", meetingId, userId);

        Integer waiting = db.jdbc.queryForObject("""
                SELECT count(*) FROM team_members t
                WHERE t.team_id = ? AND NOT EXISTS
                  (SELECT 1 FROM meeting_responses r WHERE r.meeting_id = ? AND r.user_id = t.user_id)""",
                Integer.class, m.teamId(), meetingId);
        if (waiting == 0) finalise(m, false);
    }

    /** The organiser may stop waiting and apply the finalising rule to the votes so far. */
    @Transactional
    void closeVoting(long meetingId, long userId) {
        Meeting m = lockForUpdate(meetingId, userId);
        if (m.createdBy() != userId) throw ApiException.forbidden("Only the organiser can close voting");
        if (!m.status().equals("VOTING")) throw ApiException.conflict("Voting for this meeting has already closed");
        finalise(m, true);
    }

    private void finalise(Meeting m, boolean requireAVote) {
        List<Long> members = db.memberIds(m.teamId());
        // A person can be in several teams, so their meetings must be confirmed one at a time or
        // two could take the same hour. Always locking in id order means this can never deadlock.
        for (long member : members.stream().sorted().toList()) {
            db.jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", member);
        }

        List<Interval> picked = db.jdbc.query("""
                SELECT s.starts_at, s.ends_at
                FROM meeting_slots s JOIN votes v ON v.slot_id = s.id
                WHERE s.meeting_id = ?
                GROUP BY s.id ORDER BY count(*) DESC, s.starts_at""",
                (rs, i) -> new Interval(Db.instant(rs, "starts_at"), Db.instant(rs, "ends_at")), m.id());
        if (picked.isEmpty()) {
            if (requireAVote) throw ApiException.conflict("Nobody has picked a time yet");
            db.jdbc.update("UPDATE meetings SET status = 'NO_COMMON_TIME' WHERE id = ?", m.id());
            db.notify(members, "Nobody could make any suggested time for " + m.title() + ". The organiser can set it up again with different rules.", m.id());
            return;
        }

        List<Interval> busy = busyTimes(m);
        Instant now = Instant.now();
        Interval best = picked.stream().filter(s -> SlotFinder.stillWorks(m.rules(), s, busy, now)).findFirst().orElse(null);
        if (best == null) {
            proposeAgain(m, "The times picked for " + m.title() + " are no longer free");
            return;
        }
        db.jdbc.update("UPDATE meetings SET status = 'CONFIRMED', starts_at = ?, ends_at = ? WHERE id = ?",
                Db.ts(best.start()), Db.ts(best.end()), m.id());
        db.notify(members, m.title() + " is confirmed for " + describe(best.start(), m) + ".", m.id());
    }

    // ---- dropping out and rescheduling ----------------------------------------------------

    /**
     * A member can no longer make the confirmed time. Their calendar gets that time
     * marked busy, the finder runs again from now, and the team votes on the new
     * candidates; the first one is the proposed time.
     */
    @Transactional
    void cannotAttend(long meetingId, long userId) {
        Meeting m = lockForUpdate(meetingId, userId);
        if (!m.status().equals("CONFIRMED")) throw ApiException.conflict("Only a confirmed meeting can be rescheduled");

        db.jdbc.update("INSERT INTO busy_events (user_id, title, starts_at, ends_at, source) VALUES (?, ?, ?, ?, 'manual')",
                userId, "Can't attend: " + m.title(), Db.ts(m.startsAt()), Db.ts(m.endsAt()));
        proposeAgain(m, db.userName(userId) + " can't make " + m.title());
    }

    /** Throws away the old slots and votes, finds new slots from now and starts voting again. */
    private void proposeAgain(Meeting m, String why) {
        db.jdbc.update("DELETE FROM meeting_slots WHERE meeting_id = ?", m.id()); // votes go with them
        db.jdbc.update("DELETE FROM meeting_responses WHERE meeting_id = ?", m.id());

        List<Interval> slots = findSlots(m);
        List<Long> members = db.memberIds(m.teamId());
        String status = slots.isEmpty() ? "NO_COMMON_TIME" : "VOTING";
        db.jdbc.update("UPDATE meetings SET status = ?, starts_at = NULL, ends_at = NULL WHERE id = ?", status, m.id());
        if (slots.isEmpty()) {
            db.notify(members, why + " and no other time in the window works for everyone.", m.id());
            return;
        }
        saveSlots(m.id(), slots);
        db.notify(members, why + ". Proposed new time: " + describe(slots.getFirst().start(), m)
                + ". Please confirm or pick another.", m.id());
    }

    @Transactional
    void delete(long meetingId, long userId) {
        Meeting m = lockForUpdate(meetingId, userId);
        if (m.createdBy() != userId) throw ApiException.forbidden("Only the organiser can cancel this meeting");
        List<Long> others = db.memberIds(m.teamId()).stream().filter(x -> x != userId).toList();
        db.jdbc.update("DELETE FROM meetings WHERE id = ?", meetingId);
        db.notify(others, db.userName(userId) + " cancelled " + m.title() + ".", null);
    }

    // ---- reading --------------------------------------------------------------------------

    /** Loads a meeting the caller may see (member of its team), or 404. */
    Meeting get(long meetingId, long userId) {
        Meeting m = load(meetingId);
        if (m == null || !db.isMember(m.teamId(), userId)) throw ApiException.notFound("Meeting");
        return m;
    }

    /** Meetings in the caller's teams; teamId null means all teams. */
    List<Summary> summaries(long userId, Long teamId) {
        return db.jdbc.query("""
                SELECT m.id, m.team_id, t.name AS team_name, m.title, m.status, m.starts_at, m.ends_at,
                       m.repeat_weeks, m.time_zone,
                       (m.status = 'VOTING' AND NOT EXISTS (SELECT 1 FROM meeting_responses r
                            WHERE r.meeting_id = m.id AND r.user_id = ?)) AS awaiting,
                       (SELECT count(*) FROM meeting_responses r WHERE r.meeting_id = m.id) AS responded,
                       (SELECT count(*) FROM team_members x WHERE x.team_id = m.team_id) AS members
                FROM meetings m JOIN teams t ON t.id = m.team_id
                JOIN team_members tm ON tm.team_id = m.team_id AND tm.user_id = ?
                WHERE (?::bigint IS NULL OR m.team_id = ?)
                ORDER BY m.starts_at NULLS FIRST, m.created_at DESC""",
                (rs, i) -> new Summary(rs.getLong("id"), rs.getLong("team_id"), rs.getString("team_name"),
                        rs.getString("title"), rs.getString("status"), Db.instant(rs, "starts_at"),
                        Db.instant(rs, "ends_at"), rs.getInt("repeat_weeks"), rs.getString("time_zone"),
                        rs.getBoolean("awaiting"), rs.getInt("responded"), rs.getInt("members")),
                userId, userId, teamId, teamId);
    }

    // ---- helpers --------------------------------------------------------------------------

    private Meeting lockForUpdate(long meetingId, long userId) {
        List<Meeting> rows = db.jdbc.query("SELECT * FROM meetings WHERE id = ? FOR UPDATE", MeetingService::row, meetingId);
        if (rows.isEmpty() || !db.isMember(rows.getFirst().teamId(), userId)) throw ApiException.notFound("Meeting");
        return rows.getFirst();
    }

    private Meeting load(long meetingId) {
        List<Meeting> rows = db.jdbc.query("SELECT * FROM meetings WHERE id = ?", MeetingService::row, meetingId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private List<Interval> findSlots(Meeting m) {
        List<Interval> free = SlotFinder.find(m.rules(), busyTimes(m), Instant.now(), Integer.MAX_VALUE);
        return SlotFinder.spread(free, m.rules().zone(), CANDIDATES);
    }

    /**
     * Everything that makes a member unavailable in this meeting's window: their busy
     * events and the other confirmed meetings of any team they are in.
     */
    private List<Interval> busyTimes(Meeting m) {
        Rules rules = m.rules();
        Instant from = m.firstDay().atStartOfDay(rules.zone()).toInstant();
        Instant to = m.lastDay().plusWeeks(m.repeatWeeks()).plusDays(1).atStartOfDay(rules.zone()).toInstant();
        Long[] members = db.memberIds(m.teamId()).toArray(Long[]::new);

        List<Interval> busy = new ArrayList<>(db.jdbc.query("""
                SELECT starts_at, ends_at FROM busy_events
                WHERE user_id = ANY (?) AND ends_at > ? AND starts_at < ?""",
                (rs, i) -> new Interval(Db.instant(rs, "starts_at"), Db.instant(rs, "ends_at")),
                members, Db.ts(from), Db.ts(to)));

        List<Meeting> confirmed = db.jdbc.query("""
                SELECT * FROM meetings WHERE status = 'CONFIRMED' AND id <> ? AND team_id IN
                  (SELECT team_id FROM team_members WHERE user_id = ANY (?))""",
                MeetingService::row, m.id(), members);
        for (Meeting other : confirmed) {
            ZoneId zone = ZoneId.of(other.timeZone());
            for (int week = 0; week < other.repeatWeeks(); week++) {
                busy.add(new Interval(other.startsAt().atZone(zone).plusWeeks(week).toInstant(),
                        other.endsAt().atZone(zone).plusWeeks(week).toInstant()));
            }
        }
        return busy;
    }

    private void saveSlots(long meetingId, List<Interval> slots) {
        for (Interval s : slots) {
            db.jdbc.update("INSERT INTO meeting_slots (meeting_id, starts_at, ends_at) VALUES (?, ?, ?)",
                    meetingId, Db.ts(s.start()), Db.ts(s.end()));
        }
    }

    private static final DateTimeFormatter HUMAN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH);

    static String describe(Instant start, Meeting m) {
        String when = HUMAN.format(start.atZone(ZoneId.of(m.timeZone())));
        return m.repeatWeeks() > 1 ? when + " (weekly, " + m.repeatWeeks() + " times)" : when;
    }

    static Meeting row(ResultSet rs, int i) throws SQLException {
        return new Meeting(rs.getLong("id"), rs.getLong("team_id"), rs.getString("title"), rs.getLong("created_by"),
                rs.getObject("first_day", LocalDate.class), rs.getObject("last_day", LocalDate.class),
                rs.getObject("day_start", LocalTime.class), rs.getObject("day_end", LocalTime.class),
                rs.getString("time_zone"), rs.getBoolean("weekdays_only"), rs.getInt("duration_minutes"),
                rs.getInt("repeat_weeks"), rs.getString("status"), Db.instant(rs, "starts_at"), Db.instant(rs, "ends_at"));
    }
}
