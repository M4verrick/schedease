package app.schedease;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main user journey, end to end over HTTP. */
class MeetingJourneyTest extends ApiTestBase {

    @Test
    void teamFindsATimeVotesAndReschedulesAfterADropout() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        String chloe = signUp("Chloe");

        // Ava creates a team; the others join with the invite code.
        long team = createTeam(ava, "CS206 G4");
        join(ben, team, ava);
        join(chloe, team, ava);
        assertEquals(3, ok(get("/api/teams/" + team, ava)).path("members").size());
        assertThat(messages(ava)).contains("Ben joined CS206 G4", "Chloe joined CS206 G4");

        // Calendars: Ben adds a class by hand, Chloe imports a timetable file.
        busy(ben, mon, "09:00", "10:00");
        String ics = """
                BEGIN:VCALENDAR
                BEGIN:VEVENT
                SUMMARY:Lab
                DTSTART;TZID=Asia/Singapore:%sT100000
                DTEND;TZID=Asia/Singapore:%sT110000
                END:VEVENT
                END:VCALENDAR
                """.formatted(mon.toString().replace("-", ""), mon.toString().replace("-", ""));
        assertEquals(1, ok(post("/api/events/import-ics", chloe, ics)).path("imported").asInt());

        // Ava asks for an hour on Monday between 9 and 13: only 11:00 and 12:00 are free for all.
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Sprint planning", mon, mon, "09:00", "13:00", 60, 1)));
        long id = meeting.path("id").asLong();
        assertEquals("VOTING", meeting.path("status").asString());
        String at11 = mon.atTime(11, 0).atZone(SG).toInstant().toString();
        String at12 = mon.atTime(12, 0).atZone(SG).toInstant().toString();
        assertEquals(List.of(at11, at12), slotStarts(meeting));
        assertThat(messages(ben)).contains("Ava wants to meet: Sprint planning. Pick the times you can make.");

        // Votes: 12:00 gets more votes. Ben's ballot is the last, which confirms the meeting.
        List<Long> slots = slotIds(meeting);
        ok(vote(ava, id, slots));
        ok(vote(chloe, id, List.of(slots.get(1))));
        assertEquals("VOTING", ok(get("/api/meetings/" + id, ava)).path("status").asString());
        assertTrue(ok(get("/api/meetings", ben)).get(0).path("awaitingMyVote").asBoolean());
        JsonNode confirmed = ok(vote(ben, id, List.of(slots.get(1))));
        assertEquals("CONFIRMED", confirmed.path("status").asString());
        assertEquals(at12, confirmed.path("startsAt").asString());
        assertThat(messages(chloe).getFirst()).startsWith("Sprint planning is confirmed for");

        // A second meeting in the same team now avoids the confirmed one.
        JsonNode other = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Retro", mon, mon, "09:00", "13:00", 60, 1)));
        assertEquals(List.of(at11), slotStarts(other));
        ok(delete("/api/meetings/" + other.path("id").asLong(), ava));

        // Ben drops out: the old time is blocked for him and a new time is proposed to everyone.
        JsonNode reopened = ok(post("/api/meetings/" + id + "/cant-attend", ben, null));
        assertEquals("VOTING", reopened.path("status").asString());
        assertEquals(List.of(at11), slotStarts(reopened));
        assertTrue(reopened.path("members").findValues("responded").stream().noneMatch(JsonNode::asBoolean));
        assertThat(messages(ava).getFirst()).startsWith("Ben can't make Sprint planning. Proposed new time:");
        assertThat(ok(get("/api/events", ben)).findValuesAsString("title")).contains("Can't attend: Sprint planning");

        // Everyone confirms the proposal.
        long newSlot = slotIds(reopened).getFirst();
        ok(vote(ava, id, List.of(newSlot)));
        ok(vote(ben, id, List.of(newSlot)));
        JsonNode done = ok(vote(chloe, id, List.of(newSlot)));
        assertEquals("CONFIRMED", done.path("status").asString());
        assertEquals(at11, done.path("startsAt").asString());

        // If nobody else can drop out without leaving the window empty, the meeting says so.
        JsonNode none = ok(post("/api/meetings/" + id + "/cant-attend", chloe, null));
        assertEquals("NO_COMMON_TIME", none.path("status").asString());
        assertThat(messages(ava).getFirst()).contains("no other time in the window works for everyone");
    }

    @Test
    void aTimeTakenSinceItWasSuggestedIsNeverConfirmed() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        String chloe = signUp("Chloe");
        long one = createTeam(ava, "One");
        join(ben, one, ava);
        long two = createTeam(ava, "Two");
        join(chloe, two, ava);

        // Both teams are offered 09:00 while neither meeting is confirmed yet. Ava is in both.
        JsonNode first = ok(post("/api/teams/" + one + "/meetings", ava, meetingRules("First", mon, mon, "09:00", "11:00", 60, 1)));
        JsonNode second = ok(post("/api/teams/" + two + "/meetings", ava, meetingRules("Second", mon, mon, "09:00", "11:00", 60, 1)));
        ok(vote(ava, first.path("id").asLong(), List.of(slotIds(first).getFirst())));
        assertEquals("CONFIRMED", ok(vote(ben, first.path("id").asLong(), List.of(slotIds(first).getFirst()))).path("status").asString());

        // Everyone in the second team picks 09:00 too, but Ava is now taken: a free time is proposed instead.
        long id = second.path("id").asLong();
        ok(vote(ava, id, List.of(slotIds(second).getFirst())));
        JsonNode result = ok(vote(chloe, id, List.of(slotIds(second).getFirst())));
        assertEquals("VOTING", result.path("status").asString());
        assertEquals(List.of(mon.atTime(10, 0).atZone(SG).toInstant().toString()), slotStarts(result));
        assertThat(messages(chloe).getFirst()).startsWith("The times picked for Second are no longer free. Proposed new time:");

        // A vote for a taken time does not block one that is still free.
        JsonNode third = ok(post("/api/teams/" + two + "/meetings", ava, meetingRules("Third", mon.plusDays(1), mon.plusDays(1), "09:00", "11:00", 60, 1)));
        busy(chloe, mon.plusDays(1), "09:00", "10:00");
        ok(vote(ava, third.path("id").asLong(), slotIds(third)));
        JsonNode confirmed = ok(vote(chloe, third.path("id").asLong(), slotIds(third)));
        assertEquals("CONFIRMED", confirmed.path("status").asString());
        assertEquals(third.path("slots").get(1).path("startsAt").asString(), confirmed.path("startsAt").asString());
    }

    @Test
    void aTimeThatHasAlreadyPassedIsNeverConfirmed() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        long team = createTeam(ava, "Late");
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Late", mon, mon, "09:00", "11:00", 60, 1)));
        long slot = slotIds(meeting).getFirst();
        jdbc.update("UPDATE meeting_slots SET starts_at = now() - interval '2 hours', ends_at = now() - interval '1 hour' WHERE id = ?", slot);
        JsonNode result = ok(vote(ava, meeting.path("id").asLong(), List.of(slot)));
        assertEquals("VOTING", result.path("status").asString());
        assertEquals(2, slotStarts(result).size());
    }

    @Test
    void weeklyMeetingNeedsEveryWeekFreeAndTiesGoToTheEarlierSlot() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        long team = createTeam(ava, "Weekly");
        join(ben, team, ava);
        busy(ben, mon.plusWeeks(2), "09:00", "10:00"); // only in week three

        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Stand-up", mon, mon, "09:00", "11:00", 60, 3)));
        assertEquals(List.of(mon.atTime(10, 0).atZone(SG).toInstant().toString()), slotStarts(meeting));

        JsonNode wide = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Wide", mon.plusDays(1), mon.plusDays(1), "13:00", "15:00", 60, 1)));
        List<Long> slots = slotIds(wide);
        ok(vote(ava, wide.path("id").asLong(), List.of(slots.get(1))));
        JsonNode result = ok(vote(ben, wide.path("id").asLong(), List.of(slots.get(0))));
        assertEquals(wide.path("slots").get(0).path("startsAt").asString(), result.path("startsAt").asString());
    }

    @Test
    void organiserCanCloseVotingEarlyButNotWithNoVotes() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        long team = createTeam(ava, "Early");
        join(ben, team, ava);
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Kick-off", mon, mon, "09:00", "12:00", 60, 1)));
        long id = meeting.path("id").asLong();

        assertEquals(409, post("/api/meetings/" + id + "/close", ava, null).status());
        assertEquals(403, post("/api/meetings/" + id + "/close", ben, null).status());
        ok(vote(ben, id, List.of(slotIds(meeting).get(2))));
        JsonNode closed = ok(post("/api/meetings/" + id + "/close", ava, null));
        assertEquals("CONFIRMED", closed.path("status").asString());
        assertEquals(meeting.path("slots").get(2).path("startsAt").asString(), closed.path("startsAt").asString());
        assertEquals(409, vote(ava, id, List.of()).status());
    }

    @Test
    void whenNobodyPicksAnythingTheMeetingSaysThereIsNoCommonTime() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        long team = createTeam(ava, "Solo");
        JsonNode meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Think", mon, mon, "09:00", "10:00", 60, 1)));
        JsonNode result = ok(vote(ava, meeting.path("id").asLong(), List.of()));
        assertEquals("NO_COMMON_TIME", result.path("status").asString());
    }

    @Test
    void creatingAMeetingWithNoFreeTimeIsRefusedAndLeavesNothingBehind() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        long team = createTeam(ava, "Busy");
        busy(ava, mon, "08:00", "18:00");
        Res res = post("/api/teams/" + team + "/meetings", ava, meetingRules("Never", mon, mon, "09:00", "17:00", 60, 1));
        assertEquals(422, res.status());
        assertThat(res.body().path("error").asString()).contains("No time in that window works for everyone");
        assertEquals(0, ok(get("/api/meetings", ava)).size());
    }

    @Test
    void rejectsInvalidInput() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        long team = createTeam(ava, "Checks");
        String path = "/api/teams/" + team + "/meetings";

        Map<String, Object> badZone = meetingRules("X", mon, mon, "09:00", "12:00", 60, 1);
        badZone.put("timeZone", "Mars/Olympus");
        assertEquals(400, post(path, ava, badZone).status());
        assertEquals(400, post(path, ava, meetingRules("X", mon, mon.minusDays(1), "09:00", "12:00", 60, 1)).status());
        assertEquals(400, post(path, ava, meetingRules("X", mon, mon, "12:00", "09:00", 60, 1)).status());
        assertEquals(400, post(path, ava, meetingRules("X", mon, mon.plusDays(90), "09:00", "12:00", 60, 1)).status());
        assertEquals(400, post(path, ava, meetingRules("X", mon, mon, "09:00", "12:00", 5, 1)).status());
        assertEquals(400, post(path, ava, meetingRules("", mon, mon, "09:00", "12:00", 60, 1)).status());
        assertEquals(400, post(path, ava, "{not json").status());

        long a = ok(post(path, ava, meetingRules("A", mon, mon, "09:00", "12:00", 60, 1))).path("id").asLong();
        JsonNode b = ok(post(path, ava, meetingRules("B", mon.plusDays(1), mon.plusDays(1), "09:00", "12:00", 60, 1)));
        assertEquals(400, vote(ava, a, slotIds(b)).status(), "slots of another meeting");

        assertEquals(400, post("/api/events", ava, Map.of("title", "Backwards",
                "startsAt", "2030-01-01T10:00:00Z", "endsAt", "2030-01-01T09:00:00Z")).status());
        assertEquals(400, post("/api/events/import-ics", ava, "not a calendar").status());
        assertFalse(ok(get("/api/google/status", ava)).path("enabled").asBoolean());
        assertEquals(404, get("/api/google/connect", ava).status());
    }
}
