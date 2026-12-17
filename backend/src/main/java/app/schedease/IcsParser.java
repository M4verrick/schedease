package app.schedease;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Reads busy times from an iCalendar (.ics) file, the format every calendar app exports.
 *
 * Supported: VEVENT with DTSTART/DTEND or DURATION; UTC, TZID and floating times;
 * all-day dates; weekly or daily RRULE with INTERVAL, COUNT, UNTIL and BYDAY.
 * Skipped: cancelled and "free" (TRANSP:TRANSPARENT) events. Not supported: EXDATE
 * and monthly/yearly rules (only the first occurrence of those is kept).
 */
final class IcsParser {
    record Event(String title, Instant start, Instant end) {}

    static final int MAX_OCCURRENCES = 200;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private IcsParser() {}

    /** @param defaultZone used for "floating" times and all-day events (the user's own zone) */
    static List<Event> parse(String ics, ZoneId defaultZone) {
        // Long lines are folded onto continuation lines that start with a space or tab.
        String unfolded = ics.replace("\r\n", "\n").replaceAll("\n[ \t]", "");
        List<Event> events = new ArrayList<>();
        Map<String, String> props = null;
        for (String line : unfolded.split("\n")) {
            if (line.equals("BEGIN:VEVENT")) {
                props = new HashMap<>();
            } else if (line.equals("END:VEVENT") && props != null) {
                try {
                    events.addAll(toEvents(props, defaultZone));
                } catch (DateTimeException | IllegalArgumentException e) {
                    // One malformed event should not sink the whole import.
                }
                props = null;
            } else if (props != null) {
                int colon = line.indexOf(':');
                if (colon > 0) props.putIfAbsent(line.substring(0, colon), line.substring(colon + 1));
            }
        }
        return events;
    }

    private static List<Event> toEvents(Map<String, String> props, ZoneId defaultZone) {
        if ("CANCELLED".equals(get(props, "STATUS")) || "TRANSPARENT".equals(get(props, "TRANSP"))) return List.of();
        String startKey = key(props, "DTSTART");
        if (startKey == null) return List.of();
        ZonedDateTime start = time(startKey, props.get(startKey), defaultZone);

        String endKey = key(props, "DTEND");
        ZonedDateTime end;
        if (endKey != null) {
            end = time(endKey, props.get(endKey), defaultZone);
        } else if (get(props, "DURATION") != null) {
            end = plusIsoDuration(start, get(props, "DURATION"));
        } else if (startKey.contains("VALUE=DATE")) {
            end = start.plusDays(1); // an all-day event with no end lasts that day
        } else {
            return List.of();
        }
        if (!end.isAfter(start)) return List.of();

        String summary = get(props, "SUMMARY");
        String title = summary == null || summary.isBlank() ? "Busy" : unescape(summary);
        if (title.length() > 120) title = title.substring(0, 120);
        Duration length = Duration.between(start, end);

        List<Event> result = new ArrayList<>();
        for (ZonedDateTime s : occurrences(start, get(props, "RRULE"))) {
            result.add(new Event(title, s.toInstant(), s.plus(length).toInstant()));
        }
        return result;
    }

    /** Expands a DAILY or WEEKLY rule. Same wall-clock time each day, so DST is handled by ZonedDateTime. */
    static List<ZonedDateTime> occurrences(ZonedDateTime start, String rrule) {
        if (rrule == null) return List.of(start);
        Map<String, String> rule = new HashMap<>();
        for (String part : rrule.split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2) rule.put(kv[0], kv[1]);
        }
        String freq = rule.get("FREQ");
        if (!"DAILY".equals(freq) && !"WEEKLY".equals(freq)) return List.of(start);

        int interval = Integer.parseInt(rule.getOrDefault("INTERVAL", "1"));
        int count = Math.min(Integer.parseInt(rule.getOrDefault("COUNT", String.valueOf(MAX_OCCURRENCES))), MAX_OCCURRENCES);
        Instant until = rule.containsKey("UNTIL") ? untilInstant(rule.get("UNTIL"), start.getZone()) : null;

        TreeSet<DayOfWeek> days = new TreeSet<>();
        if ("WEEKLY".equals(freq) && rule.containsKey("BYDAY")) {
            for (String d : rule.get("BYDAY").split(",")) days.add(dayOfWeek(d.substring(d.length() - 2)));
        } else {
            days.add(start.getDayOfWeek());
        }

        List<ZonedDateTime> out = new ArrayList<>();
        LocalDate firstDate = start.toLocalDate();
        // Walk forward in steps of `interval` days or weeks; at most two years.
        for (int step = 0; out.size() < count && step < 730; step++) {
            List<LocalDate> dates = new ArrayList<>();
            if ("DAILY".equals(freq)) {
                dates.add(firstDate.plusDays((long) step * interval));
            } else {
                LocalDate monday = firstDate.with(DayOfWeek.MONDAY).plusWeeks((long) step * interval);
                for (DayOfWeek d : days) dates.add(monday.plusDays(d.getValue() - 1));
            }
            for (LocalDate date : dates) {
                if (date.isBefore(firstDate)) continue;
                ZonedDateTime s = date.atTime(start.toLocalTime()).atZone(start.getZone());
                if (until != null && s.toInstant().isAfter(until)) return out;
                out.add(s);
                if (out.size() == count) return out;
            }
        }
        return out;
    }

    // ---- small parsing helpers ------------------------------------------------------------

    /** "DTSTART;TZID=Asia/Singapore" style keys: finds the property whatever its parameters. */
    private static String key(Map<String, String> props, String name) {
        for (String k : props.keySet()) {
            if (k.equals(name) || k.startsWith(name + ";")) return k;
        }
        return null;
    }

    private static String get(Map<String, String> props, String name) {
        String k = key(props, name);
        return k == null ? null : props.get(k).trim();
    }

    static ZonedDateTime time(String key, String value, ZoneId defaultZone) {
        value = value.trim();
        if (value.length() == 8) return LocalDate.parse(value, DATE).atStartOfDay(defaultZone);
        if (value.endsWith("Z")) {
            return LocalDateTime.parse(value.substring(0, value.length() - 1), DATE_TIME).atZone(ZoneOffset.UTC);
        }
        ZoneId zone = defaultZone;
        int tz = key.indexOf("TZID=");
        if (tz >= 0) {
            String id = key.substring(tz + 5).split(";")[0].replace("\"", "");
            try {
                zone = ZoneId.of(id);
            } catch (DateTimeException e) {
                // Non-standard names such as Windows zones fall back to the user's zone.
            }
        }
        return LocalDateTime.parse(value, DATE_TIME).atZone(zone);
    }

    private static Instant untilInstant(String value, ZoneId zone) {
        ZonedDateTime t = time("UNTIL", value, zone);
        return value.trim().length() == 8 ? t.plusDays(1).minusSeconds(1).toInstant() : t.toInstant();
    }

    /** iCalendar durations are ISO 8601, except that they may use weeks ("P2W") and mix days with time. */
    private static ZonedDateTime plusIsoDuration(ZonedDateTime start, String value) {
        int t = value.indexOf('T');
        String datePart = t < 0 ? value : value.substring(0, t);
        ZonedDateTime result = datePart.length() > 1 ? start.plus(Period.parse(datePart)) : start;
        return t < 0 ? result : result.plus(Duration.parse("P" + value.substring(t)));
    }

    private static DayOfWeek dayOfWeek(String twoLetters) {
        for (DayOfWeek d : DayOfWeek.values()) {
            if (d.name().startsWith(twoLetters)) return d;
        }
        throw new IllegalArgumentException("Unknown day " + twoLetters);
    }

    private static String unescape(String text) {
        return text.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\");
    }
}
