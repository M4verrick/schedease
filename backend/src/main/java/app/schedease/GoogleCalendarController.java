package app.schedease;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional Google Calendar adapter. Off unless GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET
 * and GOOGLE_REDIRECT_URI are set. It asks only for free/busy access, copies the
 * next 60 days of busy times once, and stores no Google tokens.
 *
 * Tested only against a local fake of Google's endpoints, never against real Google.
 */
@RestController
@RequestMapping("/api/google")
class GoogleCalendarController {
    record PendingLogin(long userId, Instant expires) {}

    static final String SCOPE = "https://www.googleapis.com/auth/calendar.freebusy";

    private final Db db;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    // ponytail: in-memory OAuth state, lost on restart and not shared between instances;
    // move to a table if the API ever runs as more than one process.
    private final Map<String, PendingLogin> pending = new ConcurrentHashMap<>();
    private final String clientId, clientSecret, redirectUri, authUrl, tokenUrl, apiUrl;

    GoogleCalendarController(Db db, ObjectMapper json,
                             @Value("${app.google.client-id}") String clientId,
                             @Value("${app.google.client-secret}") String clientSecret,
                             @Value("${app.google.redirect-uri}") String redirectUri,
                             @Value("${app.google.auth-url:https://accounts.google.com/o/oauth2/v2/auth}") String authUrl,
                             @Value("${app.google.token-url:https://oauth2.googleapis.com/token}") String tokenUrl,
                             @Value("${app.google.api-url:https://www.googleapis.com/calendar/v3}") String apiUrl) {
        this.db = db;
        this.json = json;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        this.apiUrl = apiUrl;
    }

    boolean enabled() {
        return !clientId.isBlank() && !clientSecret.isBlank() && !redirectUri.isBlank();
    }

    @GetMapping("/status")
    Map<String, Boolean> status() {
        return Map.of("enabled", enabled());
    }

    /** Returns the Google consent URL for the app to open in a browser. */
    @GetMapping("/connect")
    Map<String, String> connect(@RequestAttribute long userId) {
        if (!enabled()) throw new ApiException(HttpStatus.NOT_FOUND, "Google Calendar sync is not set up on this server");
        pending.values().removeIf(p -> p.expires().isBefore(Instant.now()));
        String state = Tokens.random(24); // ties Google's redirect back to this user and blocks forged callbacks
        pending.put(state, new PendingLogin(userId, Instant.now().plus(10, ChronoUnit.MINUTES)));
        String url = UriComponentsBuilder.fromUriString(authUrl)
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirectUri)
                .queryParam("response_type", "code")
                .queryParam("scope", SCOPE)
                .queryParam("state", state)
                .encode().build().toUriString();
        return Map.of("url", url);
    }

    /** Google redirects the browser here. No bearer token: the one-time state identifies the user. */
    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    @Transactional
    String callback(@RequestParam(required = false) String code, @RequestParam(required = false) String state) {
        PendingLogin login = state == null ? null : pending.remove(state);
        if (!enabled() || code == null || login == null || login.expires().isBefore(Instant.now())) {
            return page("That link has expired. Go back to SchedEase and try connecting again.");
        }
        try {
            String accessToken = post(tokenUrl, "application/x-www-form-urlencoded", form(Map.of(
                    "code", code, "client_id", clientId, "client_secret", clientSecret,
                    "redirect_uri", redirectUri, "grant_type", "authorization_code"))).path("access_token").asString();

            Instant from = Instant.now();
            Instant to = from.plus(60, ChronoUnit.DAYS);
            String query = json.writeValueAsString(Map.of(
                    "timeMin", from.toString(), "timeMax", to.toString(), "items", List.of(Map.of("id", "primary"))));
            JsonNode freeBusy = post(apiUrl + "/freeBusy", "application/json", query, accessToken);

            List<SlotFinder.Interval> busy = busyTimes(freeBusy);
            db.jdbc.update("DELETE FROM busy_events WHERE user_id = ? AND source = 'google'", login.userId());
            for (SlotFinder.Interval b : busy) {
                db.jdbc.update("INSERT INTO busy_events (user_id, title, starts_at, ends_at, source) VALUES (?, 'Google Calendar', ?, ?, 'google')",
                        login.userId(), Db.ts(b.start()), Db.ts(b.end()));
            }
            return page("Copied " + busy.size() + " busy times from Google Calendar. You can close this tab and return to SchedEase.");
        } catch (Exception e) {
            return page("Could not read your Google Calendar (" + e.getMessage() + "). Please try again.");
        }
    }

    /** Reads {"calendars": {"primary": {"busy": [{"start", "end"}]}}} from the freeBusy API. */
    static List<SlotFinder.Interval> busyTimes(JsonNode freeBusy) {
        List<SlotFinder.Interval> out = new ArrayList<>();
        for (JsonNode b : freeBusy.path("calendars").path("primary").path("busy")) {
            out.add(new SlotFinder.Interval(Instant.parse(b.path("start").asString()), Instant.parse(b.path("end").asString())));
        }
        return out;
    }

    private JsonNode post(String url, String contentType, String body) throws Exception {
        return post(url, contentType, body, null);
    }

    private JsonNode post(String url, String contentType, String body, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("Google answered " + response.statusCode());
        return json.readTree(response.body());
    }

    private static String form(Map<String, String> fields) {
        List<String> parts = new ArrayList<>();
        fields.forEach((k, v) -> parts.add(k + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8)));
        return String.join("&", parts);
    }

    private static String page(String message) {
        return "<!doctype html><meta name=viewport content='width=device-width'><title>SchedEase</title>"
                + "<p style='font:16px system-ui;max-width:32rem;margin:3rem auto;padding:0 1rem'>"
                + HtmlUtils.htmlEscape(message) + "</p>";
    }
}
