package edu.grades.grade;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 成绩异议工单的读写；跨表只返回投影，不暴露其他模块实体。 */
@Repository
class GradeAppealRepository {
    record Target(long studentId, long sheetId, Integer score) {}
    record Appeal(long id, long courseId, String courseName, long studentUserId, String status, int revision) {}

    private static final String VIEW_COLUMNS = """
            SELECT a.id, a.course_id, c.code, c.name, t.name, s.name, s.student_no,
                   a.score, a.reason, a.status, a.reply,
                   DATE_FORMAT(a.created_at, '%Y-%m-%d %H:%i:%s'),
                   DATE_FORMAT(a.handled_at, '%Y-%m-%d %H:%i:%s'), a.revision
              FROM grade_appeal a
              JOIN course c ON c.id = a.course_id
              JOIN academic_term t ON t.id = c.term_id
              JOIN student s ON s.id = a.student_id
            """;

    private final JdbcTemplate jdbc;

    GradeAppealRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 只有本人有效选课且成绩册已确认、成绩已存在时才允许提出异议。 */
    Optional<Target> studentTarget(long userId, long courseId) {
        return jdbc.query("""
            SELECT s.id, sh.id, g.score
              FROM student s
              JOIN enrollment e ON e.student_id = s.id AND e.status = 'ACTIVE'
              JOIN grade_sheet sh ON sh.course_id = e.course_id AND sh.class_group_id = e.group_class_id
                                AND sh.status = 'CONFIRMED'
              JOIN grade g ON g.sheet_id = sh.id AND g.student_id = s.id
             WHERE s.user_id = ? AND e.course_id = ?
            """, (rs, row) -> new Target(rs.getLong(1), rs.getLong(2),
            rs.getObject(3) == null ? null : rs.getInt(3)), userId, courseId).stream().findFirst();
    }

    long insert(long courseId, long studentId, long sheetId, Integer score, String reason) {
        jdbc.update("""
            INSERT INTO grade_appeal (course_id, student_id, sheet_id, score, reason)
            VALUES (?, ?, ?, ?, ?)
            """, courseId, studentId, sheetId, score, reason);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    List<GradeAppealService.AppealView> forStudent(long userId, Long courseId) {
        String sql = VIEW_COLUMNS + " WHERE s.user_id = ?";
        if (courseId != null) sql += " AND a.course_id = ?";
        return jdbc.query(sql + " ORDER BY a.id DESC LIMIT 100",
            (rs, row) -> view(rs), args(userId, courseId));
    }

    List<GradeAppealService.AppealView> forTeacher(long teacherId, Long courseId, String status) {
        String sql = VIEW_COLUMNS + " WHERE c.teacher_id = ?";
        if (courseId != null) sql += " AND a.course_id = ?";
        if (status != null) sql += " AND a.status = ?";
        return jdbc.query(sql + " ORDER BY a.id DESC LIMIT 200",
            (rs, row) -> view(rs), args(teacherId, courseId, status));
    }

    Optional<GradeAppealService.AppealView> view(long appealId) {
        return jdbc.query(VIEW_COLUMNS + " WHERE a.id = ?",
            (rs, row) -> view(rs), appealId).stream().findFirst();
    }

    Optional<Appeal> find(long appealId) {
        return jdbc.query("""
            SELECT a.id, a.course_id, c.name, s.user_id, a.status, a.revision
              FROM grade_appeal a
              JOIN course c ON c.id = a.course_id
              JOIN student s ON s.id = a.student_id
             WHERE a.id = ?
            """, (rs, row) -> new Appeal(rs.getLong(1), rs.getLong(2), rs.getString(3),
            rs.getLong(4), rs.getString(5), rs.getInt(6)), appealId).stream().findFirst();
    }

    boolean handle(Appeal appeal, String status, String reply, long handlerId) {
        int updated = jdbc.update("""
            UPDATE grade_appeal SET status = ?, reply = ?, handled_by = ?, handled_at = CURRENT_TIMESTAMP,
                                    revision = revision + 1
             WHERE id = ? AND revision = ? AND status IN ('PENDING','PROCESSING')
            """, status, reply, handlerId, appeal.id(), appeal.revision());
        if (updated != 1) return false;
        jdbc.update("""
            INSERT INTO audit_log (actor_user_id, action, target_type, target_id, detail)
            VALUES (?, 'APPEAL_HANDLE', 'GRADE_APPEAL', ?, JSON_OBJECT('from', ?, 'to', ?, 'revision', ?))
            """, handlerId, appeal.id(), appeal.status(), status, appeal.revision() + 1);
        return true;
    }

    private static Object[] args(Object... values) {
        return java.util.Arrays.stream(values).filter(java.util.Objects::nonNull).toArray();
    }

    private static GradeAppealService.AppealView view(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new GradeAppealService.AppealView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
            rs.getString(5), rs.getString(6), rs.getString(7),
            rs.getObject(8) == null ? null : rs.getInt(8), rs.getString(9), rs.getString(10),
            rs.getString(11), rs.getString(12), rs.getString(13), rs.getInt(14));
    }
}
