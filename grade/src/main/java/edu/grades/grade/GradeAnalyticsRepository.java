package edu.grades.grade;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class GradeAnalyticsRepository {
    record CourseInfo(long id, String code, String name, long termId, String termName, BigDecimal credits) {}
    record ClassInfo(long courseId, long classId, String className, String sheetStatus) {}
    record TeacherGradeRow(long courseId, String courseCode, String courseName, long classId, String className,
                           String sheetStatus, long studentId, String studentNo, String studentName, BigDecimal score) {}
    record StudentGradeRow(long courseId, String courseCode, String courseName, long termId, String termName,
                           BigDecimal credits, String teacherName, String confirmedAt, BigDecimal score, String makeupAt) {}
    record StudentCourseInfo(long courseId, long termId, String termName, BigDecimal credits) {}
    record StudentIdentity(String studentNo, String className) {}
    record AuditRow(long id, String action, String targetType, long targetId, String createdAt) {}

    private final JdbcTemplate jdbc;

    GradeAnalyticsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<CourseInfo> teacherCourses(long teacherId, Long termId) {
        String sql = """
            SELECT c.id, c.code, c.name, c.term_id, t.name AS term_name, c.credits
            FROM course c JOIN academic_term t ON t.id = c.term_id WHERE c.teacher_id = ?
            """;
        Object[] args = termId == null ? new Object[] {teacherId} : new Object[] {teacherId, termId};
        if (termId != null) sql += " AND c.term_id = ?";
        return jdbc.query(sql + " ORDER BY t.start_date DESC, c.id",
            (rs, row) -> new CourseInfo(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getLong("term_id"), rs.getString("term_name"), rs.getBigDecimal("credits")), args);
    }

    List<ClassInfo> teacherClasses(long teacherId, Long courseId) {
        String sql = """
            SELECT c.id AS course_id, cg.id AS class_id, cg.name AS class_name,
                   COALESCE(sh.status, 'NONE') AS sheet_status
            FROM course c
            JOIN course_class cc ON cc.course_id = c.id
            JOIN class_group cg ON cg.id = cc.class_group_id
            LEFT JOIN grade_sheet sh ON sh.course_id = c.id AND sh.class_group_id = cg.id
            WHERE c.teacher_id = ?
            """;
        Object[] args = courseId == null ? new Object[] {teacherId} : new Object[] {teacherId, courseId};
        if (courseId != null) sql += " AND c.id = ?";
        sql += " ORDER BY c.id, cg.id";
        return jdbc.query(sql, (rs, row) -> new ClassInfo(rs.getLong("course_id"), rs.getLong("class_id"),
            rs.getString("class_name"), rs.getString("sheet_status")), args);
    }

    CourseInfo course(long courseId) {
        return jdbc.queryForObject("""
            SELECT c.id, c.code, c.name, c.term_id, t.name AS term_name, c.credits
            FROM course c JOIN academic_term t ON t.id = c.term_id WHERE c.id = ?
            """, (rs, row) -> new CourseInfo(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
            rs.getLong("term_id"), rs.getString("term_name"), rs.getBigDecimal("credits")), courseId);
    }

    List<TeacherGradeRow> teacherGrades(long teacherId, Long courseId, Long termId) {
        String sql = """
            SELECT c.id AS course_id, c.code, c.name AS course_name, cg.id AS class_id, cg.name AS class_name,
                   COALESCE(sh.status, 'NONE') AS sheet_status,
                   s.id AS student_id, s.student_no, s.name AS student_name, g.score
            FROM course c
            JOIN enrollment e ON e.course_id = c.id AND e.status = 'ACTIVE'
            JOIN student s ON s.id = e.student_id
            JOIN class_group cg ON cg.id = e.group_class_id
            LEFT JOIN grade_sheet sh ON sh.course_id = c.id AND sh.class_group_id = e.group_class_id
            LEFT JOIN grade g ON g.sheet_id = sh.id AND g.student_id = s.id
            WHERE c.teacher_id = ?
            """;
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(teacherId);
        if (courseId != null) { sql += " AND c.id = ?"; args.add(courseId); }
        if (termId != null) { sql += " AND c.term_id = ?"; args.add(termId); }
        sql += " ORDER BY c.id, cg.id, s.student_no, s.id";
        return jdbc.query(sql, (rs, row) -> new TeacherGradeRow(rs.getLong("course_id"), rs.getString("code"),
            rs.getString("course_name"), rs.getLong("class_id"), rs.getString("class_name"),
            rs.getString("sheet_status"), rs.getLong("student_id"), rs.getString("student_no"),
            rs.getString("student_name"), rs.getBigDecimal("score")), args.toArray());
    }

    List<StudentGradeRow> studentGrades(long userId, Long termId) {
        // 只读取本人有效课程中已经最终确认的成绩，草稿和未公布分数不会进入导出。
        String sql = """
            SELECT c.id AS course_id, c.code, c.name AS course_name, c.term_id, t.name AS term_name, c.credits,
                   teacher.display_name AS teacher_name,
                   DATE_FORMAT(sh.confirmed_at, '%Y-%m-%d %H:%i:%s') AS confirmed_at, g.score,
                   DATE_FORMAT(t.makeup_at, '%Y-%m-%d %H:%i:%s') AS makeup_at
            FROM student s
            JOIN enrollment e ON e.student_id = s.id AND e.status = 'ACTIVE'
            JOIN course c ON c.id = e.course_id
            JOIN academic_term t ON t.id = c.term_id
            JOIN app_user teacher ON teacher.id = c.teacher_id
            JOIN grade_sheet sh ON sh.course_id = c.id AND sh.class_group_id = e.group_class_id
                               AND sh.status = 'CONFIRMED'
            JOIN grade g ON g.sheet_id = sh.id AND g.student_id = s.id
            WHERE s.user_id = ?
            """;
        Object[] args = termId == null ? new Object[] {userId} : new Object[] {userId, termId};
        if (termId != null) sql += " AND c.term_id = ?";
        sql += " ORDER BY t.start_date DESC, c.id";
        return jdbc.query(sql, (rs, row) -> new StudentGradeRow(rs.getLong("course_id"), rs.getString("code"),
            rs.getString("course_name"), rs.getLong("term_id"), rs.getString("term_name"), rs.getBigDecimal("credits"),
            rs.getString("teacher_name"), rs.getString("confirmed_at"), rs.getBigDecimal("score"), rs.getString("makeup_at")), args);
    }

    List<StudentCourseInfo> studentCourses(long userId, Long termId) {
        String sql = """
            SELECT c.id AS course_id, c.term_id, t.name AS term_name, c.credits
            FROM student s JOIN enrollment e ON e.student_id = s.id AND e.status = 'ACTIVE'
            JOIN course c ON c.id = e.course_id JOIN academic_term t ON t.id = c.term_id
            WHERE s.user_id = ?
            """;
        Object[] args = termId == null ? new Object[] {userId} : new Object[] {userId, termId};
        if (termId != null) sql += " AND c.term_id = ?";
        return jdbc.query(sql + " ORDER BY t.start_date DESC, c.id", (rs, row) -> new StudentCourseInfo(
            rs.getLong("course_id"), rs.getLong("term_id"), rs.getString("term_name"), rs.getBigDecimal("credits")), args);
    }

    java.util.Optional<StudentIdentity> studentIdentity(long userId) {
        return jdbc.query("""
            SELECT s.student_no, COALESCE(cg.name, '待分班')
              FROM student s LEFT JOIN class_group cg ON cg.id = s.current_class_id
             WHERE s.user_id = ?
            """, (rs, row) -> new StudentIdentity(rs.getString(1), rs.getString(2)), userId).stream().findFirst();
    }

    List<AuditRow> auditLogs(long actorId, int limit) {        return jdbc.query("""
            SELECT id, action, target_type, target_id, DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s') AS created_at
            FROM audit_log WHERE actor_user_id = ? ORDER BY id DESC LIMIT ?
            """, (rs, row) -> new AuditRow(rs.getLong("id"), rs.getString("action"), rs.getString("target_type"),
            rs.getLong("target_id"), rs.getString("created_at")), actorId, limit);
    }
}
