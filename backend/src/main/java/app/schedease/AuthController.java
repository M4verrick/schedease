package app.schedease;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
class AuthController {
    record SignUp(@NotBlank @Size(max = 80) String name,
                  @NotBlank @Email @Size(max = 200) String email,
                  @NotBlank @Size(min = 8, max = 200) String password,
                  String timeZone) {}

    record Login(@NotBlank String email, @NotBlank String password) {}

    record User(long id, String name, String email, String timeZone) {}

    record Session(String token, User user) {}

    private final JdbcTemplate db;
    private final int sessionDays;

    AuthController(JdbcTemplate db, @Value("${app.session-days}") int sessionDays) {
        this.db = db;
        this.sessionDays = sessionDays;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @PostMapping("/auth/signup")
    @ResponseStatus(HttpStatus.CREATED)
    Session signUp(@Valid @RequestBody SignUp body) {
        String zone = validZone(body.timeZone() == null ? "UTC" : body.timeZone());
        long id;
        try {
            id = db.queryForObject(
                    "INSERT INTO users (name, email, password_hash, time_zone) VALUES (?, ?, ?, ?) RETURNING id",
                    Long.class, body.name().trim(), body.email().trim(), Passwords.hash(body.password()), zone);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("An account with that email already exists");
        }
        return newSession(id);
    }

    @PostMapping("/auth/login")
    Session login(@Valid @RequestBody Login body) {
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT id, password_hash FROM users WHERE lower(email) = lower(?)", body.email().trim());
        // Same message for unknown email and wrong password, so emails cannot be probed.
        if (rows.isEmpty() || !Passwords.matches(body.password(), (String) rows.getFirst().get("password_hash"))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Wrong email or password");
        }
        return newSession((Long) rows.getFirst().get("id"));
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        String token = request.getHeader("Authorization").substring(7);
        db.update("DELETE FROM sessions WHERE token_hash = ?", Tokens.sha256(token));
    }

    @GetMapping("/me")
    User me(@RequestAttribute long userId) {
        return user(userId);
    }

    private Session newSession(long userId) {
        String token = Tokens.random(32);
        db.update("DELETE FROM sessions WHERE expires_at < now()"); // tidy up old ones as we go
        db.update("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                Tokens.sha256(token), userId,
                Db.ts(Instant.now().plus(sessionDays, ChronoUnit.DAYS)));
        return new Session(token, user(userId));
    }

    private User user(long id) {
        return db.queryForObject("SELECT id, name, email, time_zone FROM users WHERE id = ?",
                (rs, i) -> new User(rs.getLong("id"), rs.getString("name"), rs.getString("email"), rs.getString("time_zone")),
                id);
    }

    static String validZone(String zone) {
        try {
            return ZoneId.of(zone).getId();
        } catch (DateTimeException e) {
            throw ApiException.badRequest("Unknown time zone: " + zone);
        }
    }
}
