package edu.grades.roster;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RosterRepository {
    private static final String STUDENT_COLUMNS = "s.id, s.student_no, s.name, s.current_class_id, cg.name AS class_name";
    private static final String STUDENT_TABLES = " FROM student s LEFT JOIN class_group cg ON cg.id = s.current_class_id";
    private static final RowMapper<RosterResponses.Student> STUDENT_ROW = (rs, row) ->
        new RosterResponses.Student(rs.getLong("id"), rs.getString("student_no"), rs.getString("name"),
            rs.getObject("current_class_id", Long.class), rs.getString("class_name"));

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    RosterRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    List<RosterResponses.ClassGroup> listClasses() {
        return jdbc.query("""
            SELECT cg.id, cg.name, COUNT(s.id) AS student_count
            FROM class_group cg LEFT JOIN student s ON s.current_class_id = cg.id
            WHERE cg.deleted_at IS NULL
            GROUP BY cg.id, cg.name
            ORDER BY cg.name, cg.id
            """, (rs, row) -> new RosterResponses.ClassGroup(
                rs.getLong("id"), rs.getString("name"), rs.getInt("student_count")));
    }

    Optional<String> lockActiveClass(long classId) {
        // 新建学生、学生转入、班级删除与成绩确认共享这把行锁。
        return jdbc.queryForList("""
            SELECT name FROM class_group WHERE id = ? AND deleted_at IS NULL FOR UPDATE
            """, String.class, classId).stream().findFirst();
    }

    int countClassStudents(long classId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE current_class_id = ?", Integer.class, classId);
    }

    long insertClass(String name) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO class_group (name) VALUES (?)", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, name);
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    void renameClass(long classId, String name) {
        jdbc.update("UPDATE class_group SET name = ? WHERE id = ?", name, classId);
    }

    void deleteClass(long classId) {
        jdbc.update("UPDATE class_group SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", classId);
    }

    RosterResponses.StudentPage listStudents(String keyword, Long classId, int page, int size) {
        // LIKE 的转义字符只由服务端解释，搜索输入中的 % 或 _ 按字面匹配。
        String filter = " WHERE (:pattern = '' OR s.student_no LIKE :pattern ESCAPE '!'"
            + " OR s.name LIKE :pattern ESCAPE '!')";
        String pattern = keyword.isEmpty() ? "" : "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("pattern", pattern);
        if (classId != null) {
            filter += " AND s.current_class_id = :classId";
            parameters.put("classId", classId);
        }
        long total = named.queryForObject("SELECT COUNT(*) FROM student s" + filter, parameters, Long.class);
        parameters.put("size", size);
        parameters.put("offset", (long) (page - 1) * size);
        var items = named.query("SELECT " + STUDENT_COLUMNS + STUDENT_TABLES + filter
            + " ORDER BY s.student_no, s.id LIMIT :size OFFSET :offset", parameters, STUDENT_ROW);
        return new RosterResponses.StudentPage(items, page, size, total);
    }

    Optional<RosterResponses.Student> findStudentByNo(String studentNo) {
        return jdbc.query("SELECT " + STUDENT_COLUMNS + STUDENT_TABLES + " WHERE s.student_no = ?",
            STUDENT_ROW, studentNo).stream().findFirst();
    }

    boolean studentExists(long studentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM student WHERE id = ?)", Boolean.class, studentId));
    }

    Optional<StudentState> lockStudent(long studentId) {
        return jdbc.query("""
            SELECT user_id, student_no, name, current_class_id FROM student WHERE id = ? FOR UPDATE
            """, (rs, row) -> new StudentState(rs.getLong("user_id"), rs.getString("student_no"), rs.getString("name"),
                rs.getObject("current_class_id", Long.class)), studentId).stream().findFirst();
    }

    Optional<RosterResponses.Student> findStudentById(long studentId) {
        return jdbc.query("SELECT " + STUDENT_COLUMNS + STUDENT_TABLES + " WHERE s.id = ?",
            STUDENT_ROW, studentId).stream().findFirst();
    }

    List<RosterResponses.Student> listClassStudents(long classId) {
        return jdbc.query("SELECT " + STUDENT_COLUMNS + STUDENT_TABLES
            + " WHERE s.current_class_id = ? ORDER BY s.student_no, s.id", STUDENT_ROW, classId);
    }

    long insertStudent(long userId, String studentNo, String name, long classId) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO student (user_id, student_no, name, current_class_id) VALUES (?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, userId);
            statement.setString(2, studentNo);
            statement.setString(3, name);
            statement.setLong(4, classId);
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    void updateStudent(long studentId, String studentNo, String name, Long classId) {
        // 只修改学生档案。课程分组、成绩和原登录账号继续保留。
        jdbc.update("UPDATE student SET student_no = ?, name = ?, current_class_id = ? WHERE id = ?",
            studentNo, name, classId, studentId);
    }

    void auditClassChange(long actorId, String action, long classId, String oldName, String newName) {
        jdbc.update("""
            INSERT INTO audit_log (actor_user_id, action, target_type, target_id, detail)
            VALUES (?, ?, 'CLASS_GROUP', ?, JSON_OBJECT('oldName', ?, 'newName', ?))
            """, actorId, action, classId, oldName, newName);
    }

    void auditStudentMove(long actorId, long studentId, Long oldClassId, Long newClassId) {
        jdbc.update("""
            INSERT INTO audit_log (actor_user_id, action, target_type, target_id, detail)
            VALUES (?, 'STUDENT_MOVE_CLASS', 'STUDENT', ?, JSON_OBJECT('oldClassId', ?, 'newClassId', ?))
            """, actorId, studentId, oldClassId, newClassId);
    }

    record StudentState(long userId, String studentNo, String name, Long classId) {}
}
