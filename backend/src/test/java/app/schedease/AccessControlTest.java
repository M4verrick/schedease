package app.schedease;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Accounts, sessions, and the rule that nobody can see or touch another team's data. */
class AccessControlTest extends ApiTestBase {

    @Test
    void outsidersCannotSeeOrTouchAnotherTeam() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String eve = signUp("Eve"); // in a different team
        long team = createTeam(ava, "Private");
        createTeam(eve, "Eve's team");
        long meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("Secret", mon, mon, "09:00", "12:00", 60, 1))).path("id").asLong();
        List<Long> slots = slotIds(ok(get("/api/meetings/" + meeting, ava)));

        // Every team and meeting endpoint answers 404 to a non-member, so the team's existence does not leak.
        assertEquals(404, get("/api/teams/" + team, eve).status());
        assertEquals(404, post("/api/teams/" + team + "/meetings", eve, meetingRules("Mine", mon, mon, "09:00", "12:00", 60, 1)).status());
        assertEquals(404, get("/api/meetings/" + meeting, eve).status());
        assertEquals(404, vote(eve, meeting, slots).status());
        assertEquals(404, post("/api/meetings/" + meeting + "/close", eve, null).status());
        assertEquals(404, post("/api/meetings/" + meeting + "/cant-attend", eve, null).status());
        assertEquals(404, delete("/api/meetings/" + meeting, eve).status());
        assertThat(ok(get("/api/meetings", eve))).isEmpty();
        assertThat(ok(get("/api/teams", eve)).findValuesAsString("name")).containsExactly("Eve's team");

        // Eve's attempts changed nothing.
        JsonNode after = ok(get("/api/meetings/" + meeting, ava));
        assertEquals("VOTING", after.path("status").asString());
        assertThat(after.path("slots").findValues("votes")).allMatch(v -> v.asInt() == 0);

        // Busy times are private: Eve cannot delete Ava's, and never sees them.
        ok(post("/api/events", ava, Map.of("title", "Dentist", "startsAt", "2030-01-01T09:00:00Z", "endsAt", "2030-01-01T10:00:00Z")));
        long avaEvent = ok(get("/api/events", ava)).get(0).path("id").asLong();
        assertEquals(404, delete("/api/events/" + avaEvent, eve).status());
        assertThat(ok(get("/api/events", eve))).isEmpty();

        // A wrong invite code does not let anyone in; the right one does.
        assertEquals(404, post("/api/teams/join", eve, Map.of("inviteCode", "guess")).status());
        join(eve, team, ava);
        assertEquals(200, get("/api/meetings/" + meeting, eve).status());
    }

    @Test
    void onlyTheOrganiserCanCancelAMeeting() {
        LocalDate mon = nextMonday();
        String ava = signUp("Ava");
        String ben = signUp("Ben");
        long team = createTeam(ava, "T");
        join(ben, team, ava);
        long meeting = ok(post("/api/teams/" + team + "/meetings", ava, meetingRules("M", mon, mon, "09:00", "12:00", 60, 1))).path("id").asLong();
        assertEquals(403, delete("/api/meetings/" + meeting, ben).status());
        assertEquals(204, delete("/api/meetings/" + meeting, ava).status());
        assertThat(messages(ben).getFirst()).isEqualTo("Ava cancelled M.");
    }

    @Test
    void requestsNeedAValidUnexpiredSession() {
        assertEquals(401, get("/api/me", null).status());
        assertEquals(401, get("/api/me", "made-up-token").status());

        String ava = signUp("Ava");
        assertEquals("Ava", ok(get("/api/me", ava)).path("name").asString());

        jdbc.update("UPDATE sessions SET expires_at = ?", Db.ts(Instant.now().minus(1, ChronoUnit.MINUTES)));
        assertEquals(401, get("/api/me", ava).status());

        String again = ok(post("/api/auth/login", null, Map.of("email", "AVA@example.test", "password", "correct horse 42"))).path("token").asString();
        assertEquals(200, get("/api/me", again).status());
        assertEquals(204, post("/api/auth/logout", again, null).status());
        assertEquals(401, get("/api/me", again).status());
    }

    @Test
    void passwordsAreHashedAndLoginErrorsAreVague() {
        signUp("Ava");
        String stored = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertThat(stored).startsWith("pbkdf2$600000$").doesNotContain("correct horse");
        assertThat(jdbc.queryForObject("SELECT token_hash FROM sessions", String.class)).hasSize(64);

        Res wrongPassword = post("/api/auth/login", null, Map.of("email", "ava@example.test", "password", "wrong password"));
        Res unknownEmail = post("/api/auth/login", null, Map.of("email", "nobody@example.test", "password", "wrong password"));
        assertEquals(401, wrongPassword.status());
        assertEquals(wrongPassword.body(), unknownEmail.body());

        Res duplicate = post("/api/auth/signup", null, Map.of("name", "Ava 2", "email", "Ava@Example.test", "password", "another pass 1"));
        assertEquals(409, duplicate.status());
        Res shortPassword = post("/api/auth/signup", null, Map.of("name", "Bo", "email", "bo@example.test", "password", "short"));
        assertEquals(400, shortPassword.status());
    }
}
