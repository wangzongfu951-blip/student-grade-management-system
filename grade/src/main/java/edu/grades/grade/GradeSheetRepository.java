package edu.grades.grade;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class GradeSheetRepository {
    record Sheet(long id, String status, int version) {}
    record Member(long studentId, String studentNo, String name, BigDecimal score, String zeroReason,
                  BigDecimal regularScore, BigDecimal attendanceScore, BigDecimal finalScore, BigDecimal otherScore) {}
    record GradeUpdate(long studentId, Integer score, String zeroReason,
                       Integer regularScore, Integer attendanceScore, Integer finalScore, Integer otherScore) {}

    private final JdbcTemplate jdbc;

    GradeSheetRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<String> findGroupName(long courseId, long classId) {
        return jdbc.queryForList("""
            SELECT c.name FROM class_group c
            WHERE c.id = ? AND (c.deleted_at IS NULL OR EXISTS (
                SELECT 1 FROM course_class cc WHERE cc.course_id = ? AND cc.class_group_id = c.id
            ))
            """, String.class, classId, courseId).stream().findFirst();
    }

    boolean hasConfirmedGrades(long classId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM grade_sheet WHERE class_group_id = ? AND status = 'CONFIRMED')
            """, Boolean.class, classId));
    }

    void save(long sheetId, long actorId, List<GradeUpdate> updates) {
        // 只写入请求列出的成员。NULL 写回数据库用于清空，课程名单本身不变。
        if (!updates.isEmpty()) {
            jdbc.batchUpdate("""
                INSERT INTO grade (sheet_id, student_id, score, zero_reason,
                                   regular_score, attendance_score, final_score, other_score, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE score = incoming.score, zero_reason = incoming.zero_reason,
                    regular_score = incoming.regular_score, attendance_score = incoming.attendance_score,
                    final_score = incoming.final_score, other_score = incoming.other_score,
                    updated_by = incoming.updated_by, updated_at = CURRENT_TIMESTAMP
                """, updates.stream().map(update -> new Object[] {sheetId, update.studentId(), update.score(),
                    update.zeroReason(), update.regularScore(), update.attendanceScore(), update.finalScore(),
                    update.otherScore(), actorId})
                .toList());
        }
        jdbc.update("UPDATE grade_sheet SET version = version + 1 WHERE id = ?", sheetId);
    }

    void createIfMissing(long courseId, long classId) {
        // 唯一键保护首次打开；重复打开不得重置版本或已确认状态。
        jdbc.update("""
            INSERT INTO grade_sheet (course_id, class_group_id) VALUES (?, ?)
            ON DUPLICATE KEY UPDATE id = grade_sheet.id
            """, courseId, classId);
    }

    Sheet lockSheet(long courseId, long classId) {
        return jdbc.queryForObject("""
            SELECT id, status, version FROM grade_sheet
            WHERE course_id = ? AND class_group_id = ? FOR UPDATE
            """, (rs, row) -> new Sheet(rs.getLong("id"), rs.getString("status"), rs.getInt("version")),
            courseId, classId);
    }

    List<Member> members(long courseId, long classId, long sheetId) {
        // 分组查询使用加入时班级；LEFT JOIN 保留没写过成绩的成员。
        return jdbc.query("""
            SELECT s.id, s.student_no, s.name, g.score, g.zero_reason,
                   g.regular_score, g.attendance_score, g.final_score, g.other_score
            FROM enrollment e JOIN student s ON s.id = e.student_id
            LEFT JOIN grade g ON g.student_id = s.id AND g.sheet_id = ?
            WHERE e.course_id = ? AND e.group_class_id = ? AND e.status = 'ACTIVE'
            ORDER BY s.student_no
            """, (rs, row) -> new Member(rs.getLong("id"), rs.getString("student_no"),
            rs.getString("name"), rs.getBigDecimal("score"), rs.getString("zero_reason"),
            rs.getBigDecimal("regular_score"), rs.getBigDecimal("attendance_score"),
            rs.getBigDecimal("final_score"), rs.getBigDecimal("other_score")), sheetId, courseId, classId);
    }

    void confirm(long sheetId, long actorId, LocalDateTime confirmedAt) {
        jdbc.update("""
            UPDATE grade_sheet SET status = 'CONFIRMED', version = version + 1,
                confirmed_by = ?, confirmed_at = ?
            WHERE id = ?
            """, actorId, confirmedAt, sheetId);
        jdbc.update("""
            INSERT INTO audit_log (actor_user_id, action, target_type, target_id)
            VALUES (?, 'SHEET_CONFIRM', 'GRADE_SHEET', ?)
            """, actorId, sheetId);
    }
}
