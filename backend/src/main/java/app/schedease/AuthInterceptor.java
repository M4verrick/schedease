package app.schedease;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * Runs before every protected endpoint: turns "Authorization: Bearer <token>"
 * into a user id (request attribute "userId") or answers 401.
 */
@Component
class AuthInterceptor implements HandlerInterceptor {
    private final JdbcTemplate db;

    AuthInterceptor(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equals(request.getMethod())) return true; // CORS preflight
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Please log in");
        }
        List<Long> ids = db.queryForList(
                "SELECT user_id FROM sessions WHERE token_hash = ? AND expires_at > now()",
                Long.class, Tokens.sha256(header.substring(7)));
        if (ids.isEmpty()) throw new ApiException(HttpStatus.UNAUTHORIZED, "Session expired, please log in again");
        request.setAttribute("userId", ids.getFirst());
        return true;
    }
}
