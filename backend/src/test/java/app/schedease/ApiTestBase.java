package app.schedease;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Starts the real API on a random port against PostgreSQL and talks to it over HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class ApiTestBase {
    static final ZoneId SG = ZoneId.of("Asia/Singapore");
    static final ObjectMapper JSON = JsonMapper.builder().build();
    static final HttpClient HTTP = HttpClient.newHttpClient();

    record Res(int status, JsonNode body) {}

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE users, sessions, teams, team_members, busy_events, meetings, meeting_slots, "
                + "meeting_responses, votes, notifications RESTART IDENTITY CASCADE");
    }

    /** Next week's Monday in Singapore, so every test window is safely in the future. */
    static LocalDate nextMonday() {
        return LocalDate.now(SG).with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(1);
    }

    Res call(String method, String path, String token, Object body) {
        try {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            String json = body == null ? "" : body instanceof String s ? s : JSON.writeValueAsString(body);
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
            request.header("Content-Type", path.endsWith("import-ics") ? "text/calendar" : "application/json");
            if (token != null) request.header("Authorization", "Bearer " + token);
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode node = response.body().isBlank() ? JSON.nullNode() : JSON.readTree(response.body());
            return new Res(response.statusCode(), node);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    Res get(String path, String token) { return call("GET", path, token, null); }
    Res post(String path, String token, Object body) { return call("POST", path, token, body); }
    Res put(String path, String token, Object body) { return call("PUT", path, token, body); }
    Res delete(String path, String token) { return call("DELETE", path, token, null); }

    JsonNode ok(Res res) {
        if (res.status() >= 300) throw new AssertionError("HTTP " + res.status() + ": " + res.body());
        return res.body();
    }

    /** Signs up and returns the session token. */
    String signUp(String name) {
        Res res = post("/api/auth/signup", null, Map.of("name", name,
                "email", name.toLowerCase() + "@example.test", "password", "correct horse 42", "timeZone", SG.getId()));
        assertEquals(201, res.status(), res.body().toString());
        return res.body().path("token").asString();
    }

    long createTeam(String token, String name) {
        return ok(post("/api/teams", token, Map.of("name", name))).path("id").asLong();
    }

    void join(String token, long teamId, String ownerToken) {
        String code = ok(get("/api/teams/" + teamId, ownerToken)).path("inviteCode").asString();
        ok(post("/api/teams/join", token, Map.of("inviteCode", code)));
    }

    void busy(String token, LocalDate day, String from, String to) {
        ok(post("/api/events", token, Map.of("title", "Class",
                "startsAt", day.atTime(java.time.LocalTime.parse(from)).atZone(SG).toInstant().toString(),
                "endsAt", day.atTime(java.time.LocalTime.parse(to)).atZone(SG).toInstant().toString())));
    }

    Map<String, Object> meetingRules(String title, LocalDate first, LocalDate last, String from, String to, int minutes, int weeks) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("firstDay", first.toString());
        m.put("lastDay", last.toString());
        m.put("dayStart", from);
        m.put("dayEnd", to);
        m.put("timeZone", SG.getId());
        m.put("weekdaysOnly", true);
        m.put("durationMinutes", minutes);
        m.put("repeatWeeks", weeks);
        return m;
    }

    static List<Long> slotIds(JsonNode meeting) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode s : meeting.path("slots")) ids.add(s.path("id").asLong());
        return ids;
    }

    static List<String> slotStarts(JsonNode meeting) {
        List<String> starts = new ArrayList<>();
        for (JsonNode s : meeting.path("slots")) starts.add(s.path("startsAt").asString());
        return starts;
    }

    Res vote(String token, long meetingId, List<Long> slotIds) {
        return put("/api/meetings/" + meetingId + "/vote", token, Map.of("slotIds", slotIds));
    }

    List<String> messages(String token) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : ok(get("/api/notifications", token))) out.add(n.path("message").asString());
        return out;
    }
}
