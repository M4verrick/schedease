package app.schedease;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/**
 * With SEED_DEMO=true, creates a fictional demo team on first start (dates relative to today):
 * four students, their class timetables, one meeting still being voted on and one confirmed
 * weekly stand-up. Everyone's password is "schedease-demo".
 */
@Component
class DemoSeeder implements ApplicationRunner {
    static final String PASSWORD = "schedease-demo";
    static final ZoneId ZONE = ZoneId.of("Asia/Singapore");

    private final Db db;
    private final MeetingService meetings;
    private final boolean enabled;

    DemoSeeder(Db db, MeetingService meetings, @Value("${app.seed-demo}") boolean enabled) {
        this.db = db;
        this.meetings = meetings;
        this.enabled = enabled;
    }

    @Override
    @Transactional // all or nothing, so a failed seed is retried on the next start
    public void run(ApplicationArguments args) {
        if (!enabled || db.jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'ava@example.test'", Integer.class) > 0) return;

        long ava = user("Ava Tan", "ava@example.test");
        long ben = user("Ben Lim", "ben@example.test");
        long chloe = user("Chloe Ng", "chloe@example.test");
        long dev = user("Dev Raj", "dev@example.test");

        long team = db.jdbc.queryForObject("INSERT INTO teams (name, invite_code, created_by) VALUES ('CS206 G4 SchedEase', 'demo-cs206', ?) RETURNING id", Long.class, ava);
        for (long u : List.of(ava, ben, chloe, dev)) {
            db.jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?)", team, u);
        }

        // Two weeks of classes, starting next Monday.
        LocalDate monday = LocalDate.now(ZONE).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        for (int day = 0; day < 14; day++) {
            LocalDate d = monday.plusDays(day);
            DayOfWeek w = d.getDayOfWeek();
            if (w == DayOfWeek.SATURDAY || w == DayOfWeek.SUNDAY) continue;
            if (w == DayOfWeek.MONDAY || w == DayOfWeek.WEDNESDAY) busy(ava, "IS214 lecture", d, 8, 30, 11, 45);
            if (w == DayOfWeek.TUESDAY || w == DayOfWeek.THURSDAY) busy(ben, "CS206 seminar", d, 12, 0, 15, 15);
            busy(chloe, "Part-time job", d, 15, 30, 18, 0);
            if (w == DayOfWeek.FRIDAY) busy(dev, "CCA training", d, 9, 0, 13, 0);
        }

        long standUp = meetings.create(team, ava, new MeetingService.NewMeeting("Weekly stand-up",
                monday, monday.plusDays(4), LocalTime.of(9, 0), LocalTime.of(18, 0), ZONE.getId(), true, 30, 4));
        for (long u : List.of(ava, ben, chloe, dev)) meetings.vote(standUp, u, slots(standUp).subList(0, 2));

        long planning = meetings.create(team, ava, new MeetingService.NewMeeting("Sprint planning",
                monday, monday.plusDays(4), LocalTime.of(9, 0), LocalTime.of(18, 0), ZONE.getId(), true, 60, 1));
        List<Long> options = slots(planning);
        meetings.vote(planning, ava, options.subList(0, 3));
        meetings.vote(planning, ben, options.subList(1, 4));
        meetings.vote(planning, chloe, options.subList(1, 2)); // Dev has not voted yet
    }

    private long user(String name, String email) {
        return db.jdbc.queryForObject("INSERT INTO users (name, email, password_hash, time_zone) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, name, email, Passwords.hash(PASSWORD), ZONE.getId());
    }

    private void busy(long userId, String title, LocalDate day, int h1, int m1, int h2, int m2) {
        db.jdbc.update("INSERT INTO busy_events (user_id, title, starts_at, ends_at, source) VALUES (?, ?, ?, ?, 'manual')",
                userId, title, Db.ts(day.atTime(h1, m1).atZone(ZONE).toInstant()), Db.ts(day.atTime(h2, m2).atZone(ZONE).toInstant()));
    }

    private List<Long> slots(long meetingId) {
        return db.jdbc.queryForList("SELECT id FROM meeting_slots WHERE meeting_id = ? ORDER BY starts_at", Long.class, meetingId);
    }
}
