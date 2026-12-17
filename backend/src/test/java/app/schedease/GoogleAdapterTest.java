package app.schedease;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the optional Google adapter against a local fake of Google's token and
 * freeBusy endpoints. This proves our side of the exchange, not Google's real behaviour.
 */
class GoogleAdapterTest extends ApiTestBase {
    static final HttpServer FAKE_GOOGLE = startFakeGoogle();
    static final List<String> REQUESTS = new ArrayList<>();

    @DynamicPropertySource
    static void googleSettings(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + FAKE_GOOGLE.getAddress().getPort();
        registry.add("app.google.client-id", () -> "test-client");
        registry.add("app.google.client-secret", () -> "test-secret");
        registry.add("app.google.redirect-uri", () -> "http://localhost:8090/api/google/callback");
        registry.add("app.google.auth-url", () -> base + "/auth");
        registry.add("app.google.token-url", () -> base + "/token");
        registry.add("app.google.api-url", () -> base + "/calendar/v3");
    }

    @AfterAll
    static void stop() {
        FAKE_GOOGLE.stop(0);
    }

    @Test
    void connectingCopiesBusyTimesAndRejectsForgedCallbacks() {
        String ava = signUp("Ava");
        assertTrue(ok(get("/api/google/status", ava)).path("enabled").asBoolean());

        String url = ok(get("/api/google/connect", ava)).path("url").asString();
        assertThat(url).contains("scope=https://www.googleapis.com/auth/calendar.freebusy");
        String state = url.replaceAll(".*state=([^&]+).*", "$1");

        // A made-up state is refused and stores nothing.
        String forged = rawGet("/api/google/callback?code=abc&state=forged");
        assertThat(forged).contains("expired");
        assertEquals(0, ok(get("/api/events", ava)).size());

        String page = rawGet("/api/google/callback?code=good-code&state=" + state);
        assertThat(page).contains("Copied 2 busy times");
        JsonNode events = ok(get("/api/events", ava));
        assertThat(events.findValuesAsString("source")).containsExactly("google", "google");
        assertThat(REQUESTS).anyMatch(r -> r.contains("code=good-code") && r.contains("client_secret=test-secret"));
        assertThat(REQUESTS).anyMatch(r -> r.contains("Bearer fake-access-token"));

        // The state works once only.
        assertThat(rawGet("/api/google/callback?code=good-code&state=" + state)).contains("expired");
    }

    String rawGet(String path) {
        try {
            var request = java.net.http.HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
            return HTTP.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static HttpServer startFakeGoogle() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/token", exchange -> {
                REQUESTS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                reply(exchange, "{\"access_token\":\"fake-access-token\",\"expires_in\":3600}");
            });
            server.createContext("/calendar/v3/freeBusy", exchange -> {
                REQUESTS.add("auth=" + exchange.getRequestHeaders().getFirst("Authorization"));
                reply(exchange, """
                        {"calendars": {"primary": {"busy": [
                          {"start": "2030-01-07T01:00:00Z", "end": "2030-01-07T02:00:00Z"},
                          {"start": "2030-01-08T05:00:00Z", "end": "2030-01-08T06:30:00Z"}]}}}""");
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static void reply(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
