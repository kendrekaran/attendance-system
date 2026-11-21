package attendance;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A POST must come from our page. The page always sends {@code X-Requested-With: attendance}.
 * A form on another website cannot add that header.
 */
@Component
@Order(1)
public class PageHeaderFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Requested-With";
    public static final String VALUE = "attendance";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("POST".equals(request.getMethod()) && !VALUE.equals(request.getHeader(HEADER))) {
            writeJson(response, 403, "This request was not sent by the attendance page.");
            return;
        }
        chain.doFilter(request, response);
    }

    static void writeJson(HttpServletResponse response, int status, String message) throws IOException {
        byte[] bytes = ("{\"error\":" + ApiText.json(message) + "}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        response.setStatus(status);
        response.setContentType("application/json; charset=utf-8");
        response.setHeader("Cache-Control", "no-store");
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }
}
