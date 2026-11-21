package attendance;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Everything under /api and /export needs a logged-in teacher, except login and logout. */
@Component
@Order(2)
public class LoginFilter extends OncePerRequestFilter {
    private final SessionStore sessions;

    public LoginFilter(SessionStore sessions) {
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean needsLogin = path.startsWith("/api/") || path.equals("/export");
        boolean open = "POST".equals(request.getMethod())
                && (path.equals("/api/login") || path.equals("/api/logout"));
        if (needsLogin && !open && sessions.username(request) == null) {
            byte[] bytes = "{\"error\":\"Please log in first.\",\"loggedIn\":false}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            response.setStatus(401);
            response.setContentType("application/json; charset=utf-8");
            response.setHeader("Cache-Control", "no-store");
            response.setContentLength(bytes.length);
            response.getOutputStream().write(bytes);
            return;
        }
        chain.doFilter(request, response);
    }
}
