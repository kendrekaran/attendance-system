package attendance;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import jakarta.servlet.http.HttpServletRequest;

/** Remembers who is logged in. The tokens live in memory, so a restart logs everyone out. */
public class SessionStore {
    public static final String COOKIE = "session";

    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** Makes a random token for this username. Tests call this to skip the login form. */
    public String startSession(String username) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, username);
        return token;
    }

    public void forget(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    public String username(HttpServletRequest request) {
        String token = token(request);
        if (token == null) {
            return null;
        }
        return sessions.get(token);
    }

    public String token(HttpServletRequest request) {
        String cookies = request.getHeader("Cookie");
        if (cookies == null) {
            return null;
        }
        for (String cookie : cookies.split(";")) {
            String pair = cookie.trim();
            if (pair.startsWith(COOKIE + "=")) {
                return pair.substring(COOKIE.length() + 1);
            }
        }
        return null;
    }
}
