package attendance;

import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot starts Tomcat and wires the page, the database, and the hooks.
 * JDBC stays in {@link Database}; Spring is not asked to open its own connection.
 */
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class AttendanceApplication {
    /**
     * Tests set these before starting Spring, so they can use an in-memory database
     * instead of MySQL. They are null when the real website runs.
     */
    static Database testDatabase;
    static HookManager testHooks;

    public static void main(String[] args) {
        SpringApplication.run(AttendanceApplication.class, args);
    }

    @Bean(destroyMethod = "close")
    public Database database() {
        if (testDatabase != null) {
            return testDatabase;
        }
        try {
            return new Database(DbConfig.load(Path.of(DbConfig.FILE_NAME)));
        } catch (IOException ex) {
            return new Database(ex.getMessage());
        }
    }

    @Bean
    public HookManager hookManager() {
        if (testHooks != null) {
            return testHooks;
        }
        HookManager hooks = new HookManager();
        hooks.register(new ValidationHook());
        hooks.register(new FutureDateHook());
        hooks.register(new AuditHook());
        return hooks;
    }

    @Bean
    public SessionStore sessionStore() {
        return new SessionStore();
    }
}
