package attendance;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The website's pages and JSON routes. Spring Boot calls these methods for each path.
 * The database is used one request at a time, because one JDBC connection is not safe to share.
 */
@RestController
public class AttendanceController {
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final Database database;
    private final HookManager hooks;
    private final SessionStore sessions;

    public AttendanceController(Database database, HookManager hooks, SessionStore sessions) {
        this.database = database;
        this.hooks = hooks;
        this.sessions = sessions;
    }

    @GetMapping("/")
    public ResponseEntity<byte[]> page() throws IOException {
        byte[] bytes;
        try (InputStream in = AttendanceController.class.getClassLoader().getResourceAsStream("web/index.html")) {
            if (in == null) {
                return json(404, "{\"error\":" + ApiText.json("Not found.") + "}");
            }
            bytes = in.readAllBytes();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("Content-Security-Policy",
                        "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; "
                                + "img-src 'self' data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'")
                .body(bytes);
    }

    @PostMapping("/api/login")
    public ResponseEntity<byte[]> login(HttpServletRequest request) {
        Map<String, String> form = form(request);
        String username = form.getOrDefault("username", "").trim();
        String password = form.getOrDefault("password", "");
        if (username.isEmpty() || password.isEmpty()) {
            return error(400, "Enter your username and password.");
        }
        if (!ready()) {
            return databaseDown(true);
        }
        boolean correct;
        try {
            synchronized (database) {
                correct = database.checkLogin(username, password);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, true);
        }
        if (!correct) {
            return error(401, "Wrong username or password.");
        }
        String token = sessions.startSession(username);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, SessionStore.COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict")
                .contentType(MediaType.APPLICATION_JSON)
                .body(bytes("{\"ok\":true,\"username\":" + ApiText.json(username) + "}"));
    }

    @PostMapping("/api/logout")
    public ResponseEntity<byte[]> logout(HttpServletRequest request) {
        sessions.forget(sessions.token(request));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, SessionStore.COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0")
                .contentType(MediaType.APPLICATION_JSON)
                .body(bytes("{\"ok\":true}"));
    }

    @GetMapping("/api/me")
    public ResponseEntity<byte[]> me(HttpServletRequest request) {
        return json(200, "{\"loggedIn\":true,\"username\":" + ApiText.json(sessions.username(request)) + "}");
    }

    @GetMapping("/api/history")
    public ResponseEntity<byte[]> history(HttpServletRequest request) {
        int id;
        try {
            id = Integer.parseInt(form(request).getOrDefault("id", "").trim());
        } catch (NumberFormatException ex) {
            return error(400, "Select a student first.");
        }
        if (!ready()) {
            return databaseDown(false);
        }
        StudentRecord student;
        List<String[]> days;
        try {
            synchronized (database) {
                student = findStudent(id);
                if (student == null) {
                    return error(404, "That student no longer exists. Refresh the list.");
                }
                days = database.studentHistory(id);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, false);
        }
        StringBuilder out = new StringBuilder();
        out.append("{\"name\":").append(ApiText.json(student.getName()))
                .append(",\"roll\":").append(ApiText.json(student.getRollNumber()))
                .append(",\"division\":").append(ApiText.json(student.getDivision()))
                .append(",\"percent\":").append(ApiText.json(student.attendancePercent()))
                .append(",\"days\":[");
        for (int i = 0; i < days.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append("{\"date\":").append(ApiText.json(days.get(i)[0]))
                    .append(",\"status\":").append(ApiText.json(days.get(i)[1])).append('}');
        }
        out.append("]}");
        return json(200, out.toString());
    }

    @GetMapping("/api/students")
    public ResponseEntity<byte[]> listStudents(HttpServletRequest request) {
        Map<String, String> query = form(request);
        String division = divisionFilter(query.get("division"));
        LocalDate day = null;
        String dateText = query.getOrDefault("date", "").trim();
        if (!dateText.isEmpty()) {
            try {
                day = LocalDate.parse(dateText);
            } catch (DateTimeParseException ex) {
                return error(400, "Enter the date as yyyy-MM-dd.");
            }
        }
        if (!ready()) {
            return databaseDown(false);
        }
        List<StudentRecord> all;
        try {
            synchronized (database) {
                all = database.listStudents("All", day);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, false);
        }
        List<String> divisions = new ArrayList<>();
        for (StudentRecord student : all) {
            if (!divisions.contains(student.getDivision())) {
                divisions.add(student.getDivision());
            }
        }
        divisions.sort(null);
        if (!division.equals("All") && !divisions.contains(division)) {
            division = "All";
        }
        StringBuilder out = new StringBuilder();
        out.append("{\"connected\":true");
        out.append(",\"database\":").append(ApiText.json(database.location()));
        out.append(",\"division\":").append(ApiText.json(division));
        out.append(",\"date\":").append(day == null ? "null" : ApiText.json(day.toString()));
        out.append(",\"divisions\":[");
        for (int i = 0; i < divisions.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            String name = divisions.get(i);
            out.append("{\"name\":").append(ApiText.json(name))
                    .append(",\"count\":").append(countIn(all, name)).append('}');
        }
        out.append("],\"total\":").append(all.size());
        out.append(",\"students\":[");
        boolean first = true;
        for (StudentRecord student : all) {
            if (!division.equals("All") && !division.equals(student.getDivision())) {
                continue;
            }
            if (!first) {
                out.append(',');
            }
            first = false;
            appendStudent(out, student);
        }
        out.append("]}");
        return json(200, out.toString());
    }

    @PostMapping("/api/students")
    public ResponseEntity<byte[]> addStudent(HttpServletRequest request) {
        Map<String, String> form = form(request);
        String name = form.getOrDefault("name", "");
        String roll = form.getOrDefault("roll", "");
        String division = form.getOrDefault("division", "");
        try {
            hooks.beforeAddStudent(name, roll, division);
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        if (!ready()) {
            return databaseDown(true);
        }
        try {
            synchronized (database) {
                database.addStudent(name, roll, division);
            }
        } catch (SQLException ex) {
            if (Database.isDuplicateKey(ex)) {
                return error(409, "That roll number is already used.");
            }
            return databaseDown(ex, true);
        }
        String warning = after(() -> hooks.afterAddStudent(name.trim(), roll.trim(), division.trim()));
        return json(200, "{\"ok\":true,\"roll\":" + ApiText.json(roll.trim())
                + ",\"warning\":" + (warning == null ? "null" : ApiText.json(warning)) + "}");
    }

    @PostMapping("/api/students/update")
    public ResponseEntity<byte[]> updateStudent(HttpServletRequest request) {
        Map<String, String> form = form(request);
        int id;
        try {
            id = Integer.parseInt(form.getOrDefault("id", "").trim());
        } catch (NumberFormatException ex) {
            return error(400, "Select a student first.");
        }
        String name = form.getOrDefault("name", "");
        String roll = form.getOrDefault("roll", "");
        String division = form.getOrDefault("division", "");
        try {
            hooks.beforeUpdateStudent(name, roll, division);
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        if (!ready()) {
            return databaseDown(true);
        }
        try {
            synchronized (database) {
                if (!database.updateStudent(id, name, roll, division)) {
                    return error(404, "That student no longer exists. Refresh the list.");
                }
            }
        } catch (SQLException ex) {
            if (Database.isDuplicateKey(ex)) {
                return error(409, "That roll number is already used.");
            }
            return databaseDown(ex, true);
        }
        String warning = after(() -> hooks.afterUpdateStudent(name.trim(), roll.trim(), division.trim()));
        return json(200, "{\"ok\":true,\"warning\":" + (warning == null ? "null" : ApiText.json(warning)) + "}");
    }

    @PostMapping("/api/students/delete")
    public ResponseEntity<byte[]> deleteStudent(HttpServletRequest request) {
        int id;
        try {
            id = Integer.parseInt(form(request).getOrDefault("id", "").trim());
        } catch (NumberFormatException ex) {
            return error(400, "Select a student first.");
        }
        if (!ready()) {
            return databaseDown(true);
        }
        StudentRecord student;
        try {
            synchronized (database) {
                student = findStudent(id);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, true);
        }
        if (student == null) {
            return error(404, "That student no longer exists. Refresh the list.");
        }
        try {
            hooks.beforeDeleteStudent(student.getName(), student.getRollNumber());
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        try {
            synchronized (database) {
                database.deleteStudent(id);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, true);
        }
        String warning = after(() -> hooks.afterDeleteStudent(student.getName(), student.getRollNumber()));
        return json(200, "{\"ok\":true,\"warning\":" + (warning == null ? "null" : ApiText.json(warning)) + "}");
    }

    @PostMapping("/api/attendance")
    public ResponseEntity<byte[]> markAttendance(HttpServletRequest request) {
        Map<String, String> form = form(request);
        int studentId;
        try {
            studentId = Integer.parseInt(form.getOrDefault("studentId", "").trim());
        } catch (NumberFormatException ex) {
            return error(400, "Select a student first.");
        }
        LocalDate day;
        try {
            day = LocalDate.parse(form.getOrDefault("date", "").trim());
        } catch (DateTimeParseException ex) {
            return error(400, "Enter the date as yyyy-MM-dd.");
        }
        String status = form.getOrDefault("status", "").trim();
        if (!status.equals(Database.PRESENT) && !status.equals(Database.ABSENT)) {
            return error(400, "Status must be PRESENT or ABSENT.");
        }
        if (!ready()) {
            return databaseDown(true);
        }
        StudentRecord student;
        try {
            synchronized (database) {
                student = findStudent(studentId);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, true);
        }
        if (student == null) {
            return error(404, "That student no longer exists. Refresh the list.");
        }
        try {
            hooks.beforeMarkAttendance(student.getRollNumber(), day.toString(), status);
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        try {
            synchronized (database) {
                database.markAttendance(studentId, day, status);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, true);
        }
        String warning = after(() -> hooks.afterMarkAttendance(student.getRollNumber(), day.toString(), status));
        return json(200, "{\"ok\":true,\"warning\":" + (warning == null ? "null" : ApiText.json(warning)) + "}");
    }

    @PostMapping("/api/attendance/all")
    public ResponseEntity<byte[]> markWholeClass(HttpServletRequest request) {
        Map<String, String> form = form(request);
        LocalDate day;
        try {
            day = LocalDate.parse(form.getOrDefault("date", "").trim());
        } catch (DateTimeParseException ex) {
            return error(400, "Enter the date as yyyy-MM-dd.");
        }
        String marks = form.getOrDefault("marks", "").trim();
        if (marks.isEmpty()) {
            return error(400, "Mark at least one student.");
        }
        if (!ready()) {
            return databaseDown(true);
        }
        List<StudentRecord> students = new ArrayList<>();
        List<String> statuses = new ArrayList<>();
        for (String pair : marks.split(",")) {
            String[] parts = pair.split(":");
            if (parts.length != 2) {
                return error(400, "Could not read the marks.");
            }
            int studentId;
            try {
                studentId = Integer.parseInt(parts[0].trim());
            } catch (NumberFormatException ex) {
                return error(400, "Could not read the marks.");
            }
            String status = parts[1].trim();
            if (!status.equals(Database.PRESENT) && !status.equals(Database.ABSENT)) {
                return error(400, "Status must be PRESENT or ABSENT.");
            }
            StudentRecord student;
            try {
                synchronized (database) {
                    student = findStudent(studentId);
                }
            } catch (SQLException ex) {
                return databaseDown(ex, true);
            }
            if (student == null) {
                return error(404, "A student in the list no longer exists. Refresh the page.");
            }
            students.add(student);
            statuses.add(status);
        }
        try {
            for (int i = 0; i < students.size(); i++) {
                hooks.beforeMarkAttendance(students.get(i).getRollNumber(), day.toString(), statuses.get(i));
            }
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage() + " Nothing was saved.");
        }
        int present = 0;
        String warning = null;
        for (int i = 0; i < students.size(); i++) {
            try {
                synchronized (database) {
                    database.markAttendance(students.get(i).getId(), day, statuses.get(i));
                }
            } catch (SQLException ex) {
                return databaseDown(ex, true);
            }
            StudentRecord saved = students.get(i);
            String savedStatus = statuses.get(i);
            String hookWarning = after(() -> hooks.afterMarkAttendance(
                    saved.getRollNumber(), day.toString(), savedStatus));
            if (hookWarning != null) {
                warning = hookWarning;
            }
            if (statuses.get(i).equals(Database.PRESENT)) {
                present++;
            }
        }
        return json(200, "{\"ok\":true,\"saved\":" + students.size()
                + ",\"present\":" + present
                + ",\"absent\":" + (students.size() - present)
                + ",\"warning\":" + (warning == null ? "null" : ApiText.json(warning)) + "}");
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(HttpServletRequest request) throws IOException {
        String division = divisionFilter(form(request).get("division"));
        if (!ready()) {
            return databaseDown(false);
        }
        List<StudentRecord> rows;
        try {
            synchronized (database) {
                rows = database.listStudents(division);
            }
        } catch (SQLException ex) {
            return databaseDown(ex, false);
        }
        if (rows.isEmpty()) {
            return error(400, "There are no rows to export for this filter.");
        }
        try {
            hooks.beforeExport(rows.size());
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        ByteArrayOutputStream workbook = new ByteArrayOutputStream();
        ExcelExporter.write(workbook, rows);
        String fileName = ApiText.exportFileName(division);
        try {
            hooks.afterExport(rows.size(), fileName);
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(workbook.toByteArray());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<byte[]> unexpected(Exception ex) {
        ex.printStackTrace();
        return error(500, "Something went wrong on the server. " + Database.describe(ex));
    }

    private boolean ready() {
        synchronized (database) {
            return database.isConnected() || database.connect();
        }
    }

    private StudentRecord findStudent(int studentId) throws SQLException {
        for (StudentRecord student : database.listStudents("All")) {
            if (student.getId() == studentId) {
                return student;
            }
        }
        return null;
    }

    private static void appendStudent(StringBuilder out, StudentRecord student) {
        out.append("{\"id\":").append(student.getId())
                .append(",\"roll\":").append(ApiText.json(student.getRollNumber()))
                .append(",\"name\":").append(ApiText.json(student.getName()))
                .append(",\"division\":").append(ApiText.json(student.getDivision()))
                .append(",\"present\":").append(student.getPresentDays())
                .append(",\"absent\":").append(student.getAbsentDays())
                .append(",\"percent\":").append(ApiText.json(student.attendancePercent()))
                .append(",\"dayStatus\":")
                .append(student.getDayStatus() == null ? "null" : ApiText.json(student.getDayStatus()))
                .append('}');
    }

    private static int countIn(List<StudentRecord> students, String division) {
        int count = 0;
        for (StudentRecord student : students) {
            if (division.equals(student.getDivision())) {
                count++;
            }
        }
        return count;
    }

    private static String divisionFilter(String value) {
        if (value == null || value.isBlank()) {
            return "All";
        }
        return value.trim();
    }

    private static Map<String, String> form(HttpServletRequest request) {
        Map<String, String> values = new HashMap<>();
        request.getParameterMap().forEach((key, value) -> values.put(key, value.length == 0 ? "" : value[0]));
        return values;
    }

    private ResponseEntity<byte[]> databaseDown(boolean saving) {
        return databaseDown(null, saving);
    }

    private ResponseEntity<byte[]> databaseDown(SQLException ex, boolean saving) {
        String detail = ex == null ? database.getLastError() : Database.describe(ex);
        String message = "Cannot reach MySQL at " + database.location() + ".";
        if (saving) {
            message += " Nothing was saved.";
        }
        String body = "{\"connected\":false"
                + ",\"database\":" + ApiText.json(database.location())
                + ",\"error\":" + ApiText.json(message)
                + ",\"detail\":" + ApiText.json(detail) + "}";
        return json(503, body);
    }

    private static String after(Runnable action) {
        try {
            action.run();
            return null;
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
    }

    private static ResponseEntity<byte[]> error(int status, String message) {
        return json(status, "{\"error\":" + ApiText.json(message) + "}");
    }

    private static ResponseEntity<byte[]> json(int status, String body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(bytes(body));
    }

    private static byte[] bytes(String body) {
        return body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
