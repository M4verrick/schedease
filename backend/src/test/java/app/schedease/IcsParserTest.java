package app.schedease;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IcsParserTest {
    static final ZoneId SG = ZoneId.of("Asia/Singapore");

    static String calendar(String... eventLines) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" + String.join("\r\n", eventLines) + "\r\nEND:VCALENDAR\r\n";
    }

    @Test
    void readsUtcTzidFloatingAndAllDayTimes() {
        List<IcsParser.Event> events = IcsParser.parse(calendar(
                "BEGIN:VEVENT", "SUMMARY:UTC", "DTSTART:20260302T010000Z", "DTEND:20260302T020000Z", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Tokyo", "DTSTART;TZID=Asia/Tokyo:20260302T100000", "DTEND;TZID=Asia/Tokyo:20260302T110000", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Floating", "DTSTART:20260302T090000", "DTEND:20260302T100000", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Holiday", "DTSTART;VALUE=DATE:20260303", "END:VEVENT"), SG);

        assertEquals(4, events.size());
        assertEquals(Instant.parse("2026-03-02T01:00:00Z"), events.get(0).start());
        assertEquals(Instant.parse("2026-03-02T01:00:00Z"), events.get(1).start()); // 10:00 Tokyo
        assertEquals(Instant.parse("2026-03-02T01:00:00Z"), events.get(2).start()); // 09:00 in the user's zone
        assertEquals(Instant.parse("2026-03-02T16:00:00Z"), events.get(3).start()); // midnight Singapore
        assertEquals(Instant.parse("2026-03-03T16:00:00Z"), events.get(3).end());
    }

    @Test
    void unfoldsLongLinesAndUnescapesText() {
        List<IcsParser.Event> events = IcsParser.parse(calendar(
                "BEGIN:VEVENT", "SUMMARY:CS206 lecture\\, room", " 3-1", "DTSTART:20260302T010000Z",
                "DURATION:PT1H30M", "END:VEVENT"), SG);
        assertEquals("CS206 lecture, room3-1", events.getFirst().title());
        assertEquals(Instant.parse("2026-03-02T02:30:00Z"), events.getFirst().end());
    }

    @Test
    void weeklyRuleWithByDayAndCountExpands() {
        // Monday 2 March 2026, repeating Mondays and Wednesdays, 4 times in all.
        List<IcsParser.Event> events = IcsParser.parse(calendar(
                "BEGIN:VEVENT", "SUMMARY:Seminar", "DTSTART;TZID=Asia/Singapore:20260302T120000",
                "DTEND;TZID=Asia/Singapore:20260302T131500", "RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4", "END:VEVENT"), SG);
        assertEquals(List.of(
                Instant.parse("2026-03-02T04:00:00Z"), Instant.parse("2026-03-04T04:00:00Z"),
                Instant.parse("2026-03-09T04:00:00Z"), Instant.parse("2026-03-11T04:00:00Z")),
                events.stream().map(IcsParser.Event::start).toList());
    }

    @Test
    void weeklyRuleStopsAtUntilAndKeepsLocalTimeOverDst() {
        List<IcsParser.Event> events = IcsParser.parse(calendar(
                "BEGIN:VEVENT", "DTSTART;TZID=America/New_York:20260302T090000",
                "DTEND;TZID=America/New_York:20260302T100000", "RRULE:FREQ=WEEKLY;UNTIL=20260309", "END:VEVENT"), SG);
        assertEquals(List.of(Instant.parse("2026-03-02T14:00:00Z"), Instant.parse("2026-03-09T13:00:00Z")),
                events.stream().map(IcsParser.Event::start).toList());
        assertEquals("Busy", events.getFirst().title());
    }

    @Test
    void skipsCancelledFreeAndBrokenEventsButKeepsTheRest() {
        List<IcsParser.Event> events = IcsParser.parse(calendar(
                "BEGIN:VEVENT", "STATUS:CANCELLED", "DTSTART:20260302T010000Z", "DTEND:20260302T020000Z", "END:VEVENT",
                "BEGIN:VEVENT", "TRANSP:TRANSPARENT", "DTSTART:20260302T010000Z", "DTEND:20260302T020000Z", "END:VEVENT",
                "BEGIN:VEVENT", "DTSTART:not-a-date", "DTEND:20260302T020000Z", "END:VEVENT",
                "BEGIN:VEVENT", "DTSTART:20260302T020000Z", "DTEND:20260302T010000Z", "END:VEVENT",
                "BEGIN:VEVENT", "SUMMARY:Kept", "DTSTART:20260302T010000Z", "DTEND:20260302T020000Z", "END:VEVENT"), SG);
        assertEquals(1, events.size());
        assertEquals("Kept", events.getFirst().title());
    }

    @Test
    void notACalendarGivesNothing() {
        assertTrue(IcsParser.parse("hello", SG).isEmpty());
    }
}
