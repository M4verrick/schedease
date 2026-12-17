package app.schedease;

import app.schedease.SlotFinder.Interval;
import app.schedease.SlotFinder.Rules;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotFinderTest {

    static final ZoneId SG = ZoneId.of("Asia/Singapore");
    static final ZoneId NY = ZoneId.of("America/New_York");
    static final LocalDate MON = LocalDate.of(2026, 3, 2); // a Monday

    static Rules oneDay(LocalDate day, int fromHour, int toHour, ZoneId zone, int minutes) {
        return new Rules(day, day, LocalTime.of(fromHour, 0), LocalTime.of(toHour, 0), zone, false,
                Duration.ofMinutes(minutes), 1);
    }

    static Instant at(LocalDate day, int hour, int minute, ZoneId zone) {
        return day.atTime(hour, minute).atZone(zone).toInstant();
    }

    static Interval busy(LocalDate day, int h1, int m1, int h2, int m2, ZoneId zone) {
        return new Interval(at(day, h1, m1, zone), at(day, h2, m2, zone));
    }

    static List<Interval> find(Rules rules, List<Interval> busy) {
        return SlotFinder.find(rules, busy, Instant.MIN, 50);
    }

    @Test
    void emptyCalendarsGiveBackToBackSlotsWithinTheDay() {
        List<Interval> slots = find(oneDay(MON, 9, 12, SG, 60), List.of());
        assertEquals(3, slots.size());
        assertEquals(at(MON, 9, 0, SG), slots.get(0).start());
        assertEquals(at(MON, 10, 0, SG), slots.get(1).start());
        assertEquals(at(MON, 11, 0, SG), slots.get(2).start());
        assertEquals(at(MON, 12, 0, SG), slots.get(2).end()); // ends exactly at the day's end
    }

    @Test
    void slotMayStartExactlyWhenABusyEventEnds() {
        List<Interval> slots = find(oneDay(MON, 9, 11, SG, 60), List.of(busy(MON, 9, 0, 10, 0, SG)));
        assertEquals(List.of(new Interval(at(MON, 10, 0, SG), at(MON, 11, 0, SG))), slots);
    }

    @Test
    void slotMayEndExactlyWhenABusyEventStarts() {
        List<Interval> slots = find(oneDay(MON, 9, 11, SG, 60), List.of(busy(MON, 10, 0, 11, 0, SG)));
        assertEquals(List.of(new Interval(at(MON, 9, 0, SG), at(MON, 10, 0, SG))), slots);
    }

    @Test
    void oneMinuteOfOverlapRulesASlotOut() {
        List<Interval> slots = find(oneDay(MON, 9, 11, SG, 60), List.of(busy(MON, 9, 59, 10, 1, SG)));
        assertTrue(slots.isEmpty(), "both 9-10 and 10-11 touch the busy minute, and 9:30-10:30 too");
    }

    @Test
    void overlappingBusyEventsFromDifferentPeopleAreAllRespected() {
        List<Interval> busy = List.of(
                busy(MON, 9, 0, 10, 30, SG),   // person A
                busy(MON, 10, 0, 12, 0, SG),   // person B, overlaps A
                busy(MON, 13, 0, 14, 0, SG));  // person C
        List<Interval> slots = find(oneDay(MON, 9, 15, SG, 60), busy);
        assertEquals(List.of(
                new Interval(at(MON, 12, 0, SG), at(MON, 13, 0, SG)),
                new Interval(at(MON, 14, 0, SG), at(MON, 15, 0, SG))), slots);
    }

    @Test
    void busyEventSpanningMidnightBlocksBothDays() {
        LocalDate tue = MON.plusDays(1);
        Rules rules = new Rules(MON, tue, LocalTime.of(20, 0), LocalTime.of(23, 0), SG, false, Duration.ofHours(1), 1);
        Interval overnight = new Interval(at(MON, 22, 0, SG), at(tue, 21, 0, SG));
        List<Interval> slots = find(rules, List.of(overnight));
        assertEquals(List.of(
                new Interval(at(MON, 20, 0, SG), at(MON, 21, 0, SG)),
                new Interval(at(MON, 21, 0, SG), at(MON, 22, 0, SG)),
                new Interval(at(tue, 21, 0, SG), at(tue, 22, 0, SG)),
                new Interval(at(tue, 22, 0, SG), at(tue, 23, 0, SG))), slots);
    }

    @Test
    void durationLongerThanTheDailyWindowFindsNothing() {
        assertTrue(find(oneDay(MON, 9, 10, SG, 90), List.of()).isEmpty());
    }

    @Test
    void weekdaysOnlySkipsSaturdayAndSunday() {
        LocalDate sat = MON.plusDays(5);
        LocalDate nextMon = MON.plusDays(7);
        Rules rules = new Rules(sat, nextMon, LocalTime.of(9, 0), LocalTime.of(10, 0), SG, true, Duration.ofHours(1), 1);
        assertEquals(List.of(new Interval(at(nextMon, 9, 0, SG), at(nextMon, 10, 0, SG))), find(rules, List.of()));
    }

    @Test
    void dailyHoursAreInTheMeetingsZoneNotUtc() {
        // 9am in Singapore is 1am UTC.
        List<Interval> slots = find(oneDay(MON, 9, 10, SG, 60), List.of());
        assertEquals(Instant.parse("2026-03-02T01:00:00Z"), slots.getFirst().start());
    }

    @Test
    void nineToFiveStaysNineToFiveAcrossSpringForward() {
        // US clocks go forward on Sunday 8 March 2026; New York moves from UTC-5 to UTC-4.
        LocalDate fri = LocalDate.of(2026, 3, 6);
        LocalDate mon = LocalDate.of(2026, 3, 9);
        Rules rules = new Rules(fri, mon, LocalTime.of(9, 0), LocalTime.of(10, 0), NY, true, Duration.ofHours(1), 1);
        List<Interval> slots = find(rules, List.of());
        assertEquals(Instant.parse("2026-03-06T14:00:00Z"), slots.get(0).start());
        assertEquals(Instant.parse("2026-03-09T13:00:00Z"), slots.get(1).start());
    }

    @Test
    void localTimesThatDoNotExistOnTheSpringForwardNightAreSkipped() {
        LocalDate sun = LocalDate.of(2026, 3, 8); // 02:00-03:00 does not exist in New York
        List<Interval> slots = find(oneDay(sun, 1, 4, NY, 30), List.of());
        assertEquals(List.of(
                at(sun, 1, 0, NY), at(sun, 1, 30, NY), at(sun, 3, 0, NY), at(sun, 3, 30, NY)),
                slots.stream().map(Interval::start).toList());
    }

    @Test
    void weeklyMeetingNeedsEveryWeekFree() {
        Rules rules = new Rules(MON, MON, LocalTime.of(9, 0), LocalTime.of(11, 0), SG, false, Duration.ofHours(1), 3);
        // Busy 9-10 in week 3 only: 9:00 is out, 10:00 works all three weeks.
        List<Interval> slots = find(rules, List.of(busy(MON.plusWeeks(2), 9, 0, 10, 0, SG)));
        assertEquals(List.of(new Interval(at(MON, 10, 0, SG), at(MON, 11, 0, SG))), slots);
    }

    @Test
    void weeklyRepeatKeepsLocalTimeAcrossDaylightSavingChange() {
        LocalDate before = LocalDate.of(2026, 3, 2); // New York still on UTC-5
        Rules rules = new Rules(before, before, LocalTime.of(9, 0), LocalTime.of(10, 0), NY, false, Duration.ofHours(1), 2);
        // Week 2 (9 March) is after the change, so 9am there is 13:00 UTC, not 14:00.
        Interval busyWeek2At9Local = new Interval(Instant.parse("2026-03-09T13:00:00Z"), Instant.parse("2026-03-09T14:00:00Z"));
        assertTrue(find(rules, List.of(busyWeek2At9Local)).isEmpty());
    }

    @Test
    void slotsBeforeNotBeforeAreNotOffered() {
        Instant now = at(MON, 10, 15, SG);
        List<Interval> slots = SlotFinder.find(oneDay(MON, 9, 12, SG, 60), List.of(), now, 10);
        assertEquals(List.of(new Interval(at(MON, 10, 30, SG), at(MON, 11, 30, SG))), slots);
    }

    @Test
    void stopsAtTheLimit() {
        Rules week = new Rules(MON, MON.plusDays(6), LocalTime.of(9, 0), LocalTime.of(17, 0), SG, false, Duration.ofHours(1), 1);
        assertEquals(5, SlotFinder.find(week, List.of(), Instant.MIN, 5).size());
    }

    @Test
    void halfHourStepFindsGapsThatAreNotOnTheHour() {
        List<Interval> busy = List.of(busy(MON, 9, 0, 9, 30, SG), busy(MON, 10, 30, 12, 0, SG));
        List<Interval> slots = find(oneDay(MON, 9, 12, SG, 60), busy);
        assertEquals(List.of(new Interval(at(MON, 9, 30, SG), at(MON, 10, 30, SG))), slots);
    }

    @Test
    void spreadOffersEveryDayBeforeRepeatingOne() {
        Rules week = new Rules(MON, MON.plusDays(4), LocalTime.of(9, 0), LocalTime.of(17, 0), SG, true, Duration.ofMinutes(60), 1);
        List<Interval> slots = SlotFinder.spread(find(week, List.of()), SG, 8);
        assertEquals(8, slots.size());
        assertEquals(at(MON, 9, 0, SG), slots.getFirst().start(), "the earliest slot is always offered");
        assertEquals(5, slots.stream().map(s -> s.start().atZone(SG).toLocalDate()).distinct().count());
        assertEquals(at(MON, 16, 0, SG), slots.get(1).start(), "a day's second slot is its latest");
        assertEquals(slots.stream().sorted(java.util.Comparator.comparing(Interval::start)).toList(), slots);
    }

    @Test
    void spreadKeepsEverythingWhenThereIsLittleChoice() {
        List<Interval> few = find(oneDay(MON, 9, 12, SG, 60), List.of());
        assertEquals(few, SlotFinder.spread(few, SG, 8));
        assertEquals(List.of(), SlotFinder.spread(List.of(), SG, 8));
    }
}
