package attendance;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Starts the attendance website.
 * <p>
 * Spring Boot runs the page. The port is 8080. Pass another port as the first argument,
 * for example {@code 9090}. The site listens only on this computer.
 */
public class Main {
    public static final String HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8080;

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        if (args.length > 0 && !args[0].startsWith("--")) {
            try {
                port = Integer.parseInt(args[0].trim());
            } catch (NumberFormatException ex) {
                System.err.println("Port must be a number. Found: " + args[0]);
                System.exit(1);
            }
        }

        SpringApplication app = new SpringApplication(AttendanceApplication.class);
        ConfigurableApplicationContext context = app.run(
                "--server.port=" + port,
                "--server.address=" + HOST);
        Database database = context.getBean(Database.class);
        String actualPort = context.getEnvironment().getProperty("local.server.port", String.valueOf(port));
        System.out.println("Attendance website: http://localhost:" + actualPort);
        if (database.isConnected() || database.connect()) {
            System.out.println("MySQL connected at " + database.location() + ".");
        } else {
            System.out.println("MySQL is not reachable at " + database.location() + ": " + database.getLastError());
            System.out.println("The page will say so. Start MySQL, load schema.sql, then click Retry.");
        }
        System.out.println("Log in with username admin and password admin123.");
        System.out.println("Press Ctrl+C to stop.");
    }
}
