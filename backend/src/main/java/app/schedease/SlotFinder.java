package app.schedease;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Finds times when nobody in a group is busy. Pure function: no database, no clock.
 *
 * Intervals are half-open [start, end), so a slot may start exactly when a busy
 * event ends. Daily hours are wall-clock times in the meeting's zone, so
 * "9:00 to 17:00" stays 9 to 5 across a daylight-saving change.
 */
public final class SlotFinder {

    public record Interval(Instant start, Instant end) {
        boolean overlaps(Instant otherStart, Instant otherEnd) {
            return start.isBefore(otherEnd) && end.isAfter(otherStart);
        }
    }

    /**
     * @param firstDay    first day a meeting may happen (inclusive)
     * @param lastDay     last day the first occurrence may happen (inclusive)
     * @param dayStart    earliest local start time each day
     * @param dayEnd      latest local end time each day
     * @param repeatWeeks 1 for a one-off; n for the same time every week n times
     */
    public record Rules(LocalDate firstDay, LocalDate lastDay, LocalTime dayStart, LocalTime dayEnd,
                        ZoneId zone, boolean weekdaysOnly, Duration duration, int repeatWeeks) {}

    /** Candidate start times are tried every 30 minutes from dayStart. */
    static final int STEP_MINUTES = 30;

    private SlotFinder() {}

    /**
     * Returns up to {@code limit} non-overlapping slots, earliest first. A slot is
     * returned only if every weekly occurrence is free of every busy interval.
     * The returned interval is the first occurrence.
     */
    // ponytail: checks each candidate against every busy interval (slots x events);
    // fine for a student group's few hundred events, sort + sweep if it ever is not.
    public static List<Interval> find(Rules rules, List<Interval> busy, Instant notBefore, int limit) {
        List<Interval> found = new ArrayList<>();
        long durationMin = rules.duration().toMinutes();
        int dayStartMin = rules.dayStart().toSecondOfDay() / 60;
        int dayEndMin = rules.dayEnd().toSecondOfDay() / 60;

        for (LocalDate day = rules.firstDay(); !day.isAfter(rules.lastDay()); day = day.plusDays(1)) {
            if (rules.weekdaysOnly() && isWeekend(day)) continue;
            Instant lastEnd = Instant.MIN; // keeps slots on the same day from overlapping

            for (int m = dayStartMin; m + durationMin <= dayEndMin; m += STEP_MINUTES) {
                LocalDateTime localStart = day.atTime(LocalTime.ofSecondOfDay(m * 60L));
                List<Interval> occurrences = occurrences(rules, localStart);
                if (occurrences == null) continue; // falls in a daylight-saving gap

                Interval first = occurrences.getFirst();
                if (first.start().isBefore(notBefore) || first.start().isBefore(lastEnd)) continue;
                if (occurrences.stream().allMatch(o -> isFree(o, busy))) {
                    found.add(first);
                    lastEnd = first.end();
                    if (found.size() == limit) return found;
                }
            }
        }
        return found;
    }

    /**
     * Cuts a long list of free slots down to {@code limit} that give people a real choice: one from every
     * day before a second from any day, and within a day the earliest, then the latest, then the middle.
     * The earliest slot of all is always kept. Returned earliest first.
     */
    public static List<Interval> spread(List<Interval> slots, ZoneId zone, int limit) {
        Map<LocalDate, List<Interval>> byDay = new TreeMap<>();
        for (Interval s : slots) byDay.computeIfAbsent(s.start().atZone(zone).toLocalDate(), d -> new ArrayList<>()).add(s);
        List<Interval> chosen = new ArrayList<>();
        while (chosen.size() < limit && !byDay.isEmpty()) {
            for (List<Interval> day : byDay.values()) {
                if (chosen.size() == limit) break;
                boolean untouched = chosen.stream().noneMatch(c -> sameDay(c, day.getFirst(), zone));
                boolean once = chosen.stream().filter(c -> sameDay(c, day.getFirst(), zone)).count() == 1;
                int pick = untouched ? 0 : once ? day.size() - 1 : day.size() / 2;
                chosen.add(day.remove(pick));
            }
            byDay.values().removeIf(List::isEmpty);
        }
        chosen.sort(Comparator.comparing(Interval::start));
        return chosen;
    }

    private static boolean sameDay(Interval a, Interval b, ZoneId zone) {
        return a.start().atZone(zone).toLocalDate().equals(b.start().atZone(zone).toLocalDate());
    }

    /** Whether a slot suggested earlier still works: in the future, and every weekly occurrence free. */
    public static boolean stillWorks(Rules rules, Interval slot, List<Interval> busy, Instant notBefore) {
        if (slot.start().isBefore(notBefore)) return false;
        List<Interval> occurrences = occurrences(rules, slot.start().atZone(rules.zone()).toLocalDateTime());
        return occurrences != null && occurrences.stream().allMatch(o -> isFree(o, busy));
    }

    /** The meeting's weekly occurrences, or null if one of them is not a valid local time or overruns the day. */
    static List<Interval> occurrences(Rules rules, LocalDateTime localStart) {
        List<Interval> result = new ArrayList<>();
        for (int week = 0; week < rules.repeatWeeks(); week++) {
            LocalDateTime local = localStart.plusWeeks(week);
            if (rules.zone().getRules().getValidOffsets(local).isEmpty()) return null;
            ZonedDateTime start = local.atZone(rules.zone());
            Instant end = start.toInstant().plus(rules.duration());
            // Real elapsed time can differ from wall-clock time on a DST night.
            if (end.atZone(rules.zone()).toLocalDateTime().isAfter(local.toLocalDate().atTime(rules.dayEnd()))) return null;
            result.add(new Interval(start.toInstant(), end));
        }
        return result;
    }

    private static boolean isFree(Interval slot, List<Interval> busy) {
        for (Interval b : busy) {
            if (b.overlaps(slot.start(), slot.end())) return false;
        }
        return true;
    }

    private static boolean isWeekend(LocalDate day) {
        DayOfWeek d = day.getDayOfWeek();
        return d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }
}
