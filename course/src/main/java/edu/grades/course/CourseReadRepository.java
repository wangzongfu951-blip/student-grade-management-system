package edu.grades.course;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.hibernate.query.NativeQuery;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

// 跨表读取只返回查询投影，控制器和业务层不接触其他模块的持久化实体。
@Repository
class CourseReadRepository {
    private final EntityManager entityManager;

    CourseReadRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    OptionalLong findOwner(long courseId) {
        List<?> owners = entityManager.createNativeQuery("SELECT teacher_id FROM course WHERE id = :courseId")
                .setParameter("courseId", courseId)
                .getResultList();
        return owners.stream().mapToLong(value -> ((Number) value).longValue()).findFirst();
    }

    List<CourseResponses.Summary> summaries(long teacherId, Long courseId, Long termId) {
        // 有效成员才进入统计分母，缺失成绩行与 NULL 都计入未录入。
        String sql = """
                SELECT c.id, c.code, c.name, c.term_id, t.name AS term_name, c.credits,
                       COUNT(e.id), COUNT(e.id) - COUNT(g.score),
                       COUNT(CASE WHEN g.score < 60 THEN 1 END),
                       COUNT(CASE WHEN sh.status = 'CONFIRMED' THEN 1 END),
                       c.category
                  FROM course c
                  JOIN academic_term t ON t.id = c.term_id
                  LEFT JOIN enrollment e ON e.course_id = c.id AND e.status = 'ACTIVE'
                  LEFT JOIN grade_sheet sh ON sh.course_id = e.course_id AND sh.class_group_id = e.group_class_id
                  LEFT JOIN grade g ON g.sheet_id = sh.id AND g.student_id = e.student_id
                 WHERE c.teacher_id = :teacherId
                """;
        if (courseId != null) sql += " AND c.id = :courseId\n";
        if (termId != null) sql += " AND c.term_id = :termId\n";
        var query = entityManager.createNativeQuery(sql + "GROUP BY c.id, c.code, c.name, c.term_id, t.name, c.credits, c.category ORDER BY t.start_date DESC, c.id")
                .setParameter("teacherId", teacherId);
        if (courseId != null) query.setParameter("courseId", courseId);
        if (termId != null) query.setParameter("termId", termId);
        return rows(query).stream().map(row -> {
            int members = ((Number) row[6]).intValue();
            int confirmed = ((Number) row[9]).intValue();
            return new CourseResponses.Summary(((Number) row[0]).longValue(), (String) row[1], (String) row[2],
                    ((Number) row[3]).longValue(), (String) row[4], (java.math.BigDecimal) row[5], (String) row[10],
                    members, ((Number) row[7]).intValue(), ((Number) row[8]).intValue(),
                    members > 0 && confirmed == members);
        }).toList();
    }

    List<CourseResponses.ClassGroup> classes(long courseId) {
        return classStats(courseId).stream().map(group -> new CourseResponses.ClassGroup(group.classId(),
                group.className(), group.sheetStatus(), group.total())).toList();
    }

    List<CourseResponses.ClassStats> classStats(long courseId) {
        // 课程分组取加入时保存的班级标识，学生转班不会改变该分组。
        var query = entityManager.createNativeQuery("""
                SELECT cg.id, cg.name,
                       CASE WHEN COUNT(e.id) = 0 THEN 'NONE' ELSE COALESCE(sh.status, 'NONE') END,
                       COUNT(e.id), COUNT(g.score), COUNT(CASE WHEN g.score < 60 THEN 1 END)
                  FROM course_class cc
                  JOIN class_group cg ON cg.id = cc.class_group_id
                  LEFT JOIN grade_sheet sh ON sh.course_id = cc.course_id AND sh.class_group_id = cc.class_group_id
                  LEFT JOIN enrollment e ON e.course_id = cc.course_id AND e.group_class_id = cc.class_group_id
                                         AND e.status = 'ACTIVE'
                  LEFT JOIN grade g ON g.sheet_id = sh.id AND g.student_id = e.student_id
                 WHERE cc.course_id = :courseId
                 GROUP BY cg.id, cg.name, sh.status
                 ORDER BY cg.id
                """).setParameter("courseId", courseId);
        return rows(query).stream().map(row -> {
            int total = ((Number) row[3]).intValue();
            int entered = ((Number) row[4]).intValue();
            return new CourseResponses.ClassStats(((Number) row[0]).longValue(), (String) row[1],
                    (String) row[2], total, entered, total - entered, ((Number) row[5]).intValue());
        }).toList();
    }

    List<CourseResponses.Member> members(long courseId, Long classId) {
        // 教师看到的名单基于有效成员，分数允许为空和真实的 0。
        String sql = """
                SELECT s.id, s.student_no, s.name, cg.id, COALESCE(e.group_class_name, cg.name) AS class_name,
                       g.score, g.zero_reason, g.regular_score, g.attendance_score, g.final_score, g.other_score
                  FROM enrollment e
                  JOIN student s ON s.id = e.student_id
                  JOIN class_group cg ON cg.id = e.group_class_id
                  LEFT JOIN grade_sheet sh ON sh.course_id = e.course_id AND sh.class_group_id = e.group_class_id
                  LEFT JOIN grade g ON g.sheet_id = sh.id AND g.student_id = e.student_id
                 WHERE e.course_id = :courseId AND e.status = 'ACTIVE'
                """;
        if (classId != null) sql += " AND e.group_class_id = :classId\n";
        var query = entityManager.createNativeQuery(sql + "ORDER BY s.student_no, s.id")
                .setParameter("courseId", courseId);
        if (classId != null) query.setParameter("classId", classId);
        return rows(query).stream().map(row -> new CourseResponses.Member(((Number) row[0]).longValue(),
                (String) row[1], (String) row[2], ((Number) row[3]).longValue(), (String) row[4],
                score(row[5]), (String) row[6], score(row[7]), score(row[8]), score(row[9]), score(row[10]))).toList();
    }

    List<VisibleCourse> studentCourses(long userId, Long courseId, Long termId) {
        // 先查本人参加的课程和公布状态，草稿成绩册不会匹配，且本查询不接触分数。
        String sql = """
                SELECT c.id, c.code, c.name, c.term_id, t.name AS term_name, c.credits, c.category,
                       teacher.display_name, sh.id, DATE_FORMAT(sh.confirmed_at, '%Y-%m-%d %H:%i:%s'),
                       DATE_FORMAT(t.makeup_at, '%Y-%m-%d %H:%i:%s') AS makeup_at
                  FROM student s
                  JOIN enrollment e ON e.student_id = s.id AND e.status = 'ACTIVE'
                  JOIN course c ON c.id = e.course_id
                  JOIN academic_term t ON t.id = c.term_id
                  JOIN app_user teacher ON teacher.id = c.teacher_id
                  LEFT JOIN grade_sheet sh ON sh.course_id = e.course_id AND sh.class_group_id = e.group_class_id
                                         AND sh.status = 'CONFIRMED'
                 WHERE s.user_id = :userId
                """;
        if (courseId != null) sql += " AND c.id = :courseId\n";
        if (termId != null) sql += " AND c.term_id = :termId\n";
        var query = entityManager.createNativeQuery(sql + "ORDER BY t.start_date DESC, c.id").setParameter("userId", userId);
        if (courseId != null) query.setParameter("courseId", courseId);
        if (termId != null) query.setParameter("termId", termId);
        return rows(query).stream().map(row -> new VisibleCourse(((Number) row[0]).longValue(), (String) row[1],
                (String) row[2], ((Number) row[3]).longValue(), (String) row[4], (java.math.BigDecimal) row[5],
                (String) row[6], (String) row[7], row[8] == null ? null : ((Number) row[8]).longValue(),
                (String) row[9], (String) row[10])).toList();
    }

    Map<Long, PublishedGrade> publishedScores(long userId, List<Long> sheetIds) {
        if (sheetIds.isEmpty()) return Map.of();
        // 二次限定确认状态、本人及所属分组，只读取允许公布给该账号的成绩。
        var query = entityManager.createNativeQuery("""
                SELECT g.sheet_id, g.score, g.zero_reason,
                       g.regular_score, g.attendance_score, g.final_score, g.other_score
                  FROM student s
                  JOIN enrollment e ON e.student_id = s.id AND e.status = 'ACTIVE'
                  JOIN grade_sheet sh ON sh.course_id = e.course_id AND sh.class_group_id = e.group_class_id
                                    AND sh.status = 'CONFIRMED'
                  JOIN grade g ON g.sheet_id = sh.id AND g.student_id = s.id
                 WHERE s.user_id = :userId AND sh.id IN (:sheetIds)
                """).setParameter("userId", userId);
        query.unwrap(NativeQuery.class).setParameterList("sheetIds", sheetIds);
        Map<Long, PublishedGrade> result = new HashMap<>();
        for (Object[] row : rows(query)) {
            result.put(((Number) row[0]).longValue(), new PublishedGrade(score(row[1]), (String) row[2],
                score(row[3]), score(row[4]), score(row[5]), score(row[6])));
        }
        return result;
    }

    private static Integer score(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    // JPA 原生查询针对多列投影约定返回 Object[]。
    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query query) {
        return query.getResultList();
    }

    record VisibleCourse(long id, String code, String name, long termId, String termName,
                         java.math.BigDecimal credits, String category, String teacherName, Long publishedSheetId,
                         String confirmedAt, String makeupAt) {}

    record PublishedGrade(Integer score, String zeroReason,
                          Integer regularScore, Integer attendanceScore, Integer finalScore, Integer otherScore) {}
}
