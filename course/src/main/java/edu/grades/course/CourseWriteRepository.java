package edu.grades.course;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

@Repository
class CourseWriteRepository {
    private final EntityManager database;

    CourseWriteRepository(EntityManager database) {
        this.database = database;
    }

    OptionalLong findOwnerForUpdate(long courseId) {
        var owners = database.createNativeQuery("SELECT teacher_id FROM course WHERE id = :courseId FOR UPDATE")
                .setParameter("courseId", courseId).getResultList();
        return owners.isEmpty() ? OptionalLong.empty() : OptionalLong.of(((Number) owners.get(0)).longValue());
    }

    long insertCourse(long teacherId, String code, String name, Long termId, java.math.BigDecimal credits,
                      String category) {
        database.createNativeQuery("""
                INSERT INTO course (teacher_id, code, name, term_id, credits, category)
                VALUES (:teacherId, :code, :name,
                        COALESCE(:termId, (SELECT id FROM academic_term WHERE is_current = 1 ORDER BY id DESC LIMIT 1)),
                        COALESCE(:credits, 3.0),
                        COALESCE(:category, 'REQUIRED'))
                """)
                .setParameter("teacherId", teacherId).setParameter("code", code).setParameter("name", name)
                .setParameter("termId", termId).setParameter("credits", credits)
                .setParameter("category", category).executeUpdate();
        Number id = (Number) database.createNativeQuery("""
                SELECT id FROM course WHERE teacher_id = :teacherId AND code = :code
                """).setParameter("teacherId", teacherId).setParameter("code", code).getSingleResult();
        return id.longValue();
    }

    void updateCourse(long courseId, String code, String name, Long termId, java.math.BigDecimal credits,
                      String category) {
        // PATCH 中缺少的字段沿用库里现有的值；外键拒绝不存在的学期。
        database.createNativeQuery("""
                UPDATE course SET code = COALESCE(:code, code), name = COALESCE(:name, name),
                    term_id = COALESCE(:termId, term_id), credits = COALESCE(:credits, credits),
                    category = COALESCE(:category, category)
                WHERE id = :courseId
                """)
                .setParameter("courseId", courseId).setParameter("code", code).setParameter("name", name)
                .setParameter("termId", termId).setParameter("credits", credits)
                .setParameter("category", category).executeUpdate();
    }

    Optional<Enrollment> enrollment(long courseId, long studentId) {
        List<?> rows = database.createNativeQuery("""
                SELECT id, student_id, group_class_id, status FROM enrollment
                WHERE course_id = :courseId AND student_id = :studentId
                """).setParameter("courseId", courseId).setParameter("studentId", studentId).getResultList();
        return rows.stream().findFirst().map(CourseWriteRepository::enrollmentRow);
    }

    Map<Long, Enrollment> enrollments(long courseId) {
        List<?> rows = database.createNativeQuery("""
                SELECT id, student_id, group_class_id, status FROM enrollment WHERE course_id = :courseId
                """).setParameter("courseId", courseId).getResultList();
        Map<Long, Enrollment> byStudentId = new HashMap<>();
        for (Object row : rows) {
            var enrollment = enrollmentRow(row);
            byStudentId.put(enrollment.studentId(), enrollment);
        }
        return byStudentId;
    }

    boolean isConfirmed(long courseId, long classId) {
        List<?> rows = database.createNativeQuery("""
                SELECT status FROM grade_sheet WHERE course_id = :courseId AND class_group_id = :classId
                """).setParameter("courseId", courseId).setParameter("classId", classId).getResultList();
        return !rows.isEmpty() && "CONFIRMED".equals(rows.get(0));
    }

    void ensureCourseClass(long courseId, long classId) {
        database.createNativeQuery("""
                INSERT INTO course_class (course_id, class_group_id) VALUES (:courseId, :classId)
                ON DUPLICATE KEY UPDATE id = course_class.id
                """).setParameter("courseId", courseId).setParameter("classId", classId).executeUpdate();
    }

    void activate(long courseId, long classId, long studentId, Enrollment enrollment) {
        if (enrollment == null) {
            database.createNativeQuery("""
                    INSERT INTO enrollment (course_id, group_class_id, group_class_name, student_id)
                    VALUES (:courseId, :classId, (SELECT name FROM class_group WHERE id = :classId), :studentId)
                    """).setParameter("courseId", courseId).setParameter("classId", classId)
                    .setParameter("studentId", studentId).executeUpdate();
            return;
        }
        // 已移出的关系单独复用，重新加入时取当前班级并重置加入时间与名称快照。
        database.createNativeQuery("""
                UPDATE enrollment SET status = 'ACTIVE', group_class_id = :classId,
                    group_class_name = (SELECT name FROM class_group WHERE id = :classId),
                    joined_at = CURRENT_TIMESTAMP, removed_at = NULL
                WHERE id = :id AND status = 'REMOVED'
                """).setParameter("id", enrollment.id()).setParameter("classId", classId).executeUpdate();
    }

    boolean hasScore(long courseId, Enrollment enrollment) {
        List<?> rows = database.createNativeQuery("""
                SELECT g.score FROM grade g
                JOIN grade_sheet sh ON sh.id = g.sheet_id
                WHERE sh.course_id = :courseId AND sh.class_group_id = :classId
                      AND g.student_id = :studentId AND g.score IS NOT NULL
                """).setParameter("courseId", courseId).setParameter("classId", enrollment.classId())
                .setParameter("studentId", enrollment.studentId()).getResultList();
        return !rows.isEmpty();
    }

    void remove(long courseId, Enrollment enrollment, long actorId) {
        // BR07 已在写入前判定无分数，此处清除可能存在的空成绩行。
        database.createNativeQuery("""
                DELETE g FROM grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
                WHERE sh.course_id = :courseId AND sh.class_group_id = :classId
                      AND g.student_id = :studentId AND g.score IS NULL
                """).setParameter("courseId", courseId).setParameter("classId", enrollment.classId())
                .setParameter("studentId", enrollment.studentId()).executeUpdate();
        database.createNativeQuery("""
                UPDATE enrollment SET status = 'REMOVED', removed_at = CURRENT_TIMESTAMP WHERE id = :id
                """).setParameter("id", enrollment.id()).executeUpdate();
        database.createNativeQuery("""
                INSERT INTO audit_log (actor_user_id, action, target_type, target_id, detail)
                VALUES (:actorId, 'MEMBER_REMOVE', 'ENROLLMENT', :id,
                        JSON_OBJECT('courseId', :courseId, 'classId', :classId, 'studentId', :studentId))
                """).setParameter("actorId", actorId).setParameter("id", enrollment.id())
                .setParameter("courseId", courseId).setParameter("classId", enrollment.classId())
                .setParameter("studentId", enrollment.studentId()).executeUpdate();
    }

    private static Enrollment enrollmentRow(Object value) {
        Object[] row = (Object[]) value;
        return new Enrollment(((Number) row[0]).longValue(), ((Number) row[1]).longValue(),
                ((Number) row[2]).longValue(), "ACTIVE".equals(row[3]));
    }

    record Enrollment(long id, long studentId, long classId, boolean active) {}
}
