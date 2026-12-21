package edu.grades.identity;

import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** 通知查询、已读及跨模块通知写入；通过原生 SQL 保持模块依赖单向。 */
@Service
public class NotificationService {
    private final EntityManager database;

    NotificationService(EntityManager database) {
        this.database = database;
    }

    public record NotificationView(long id, String category, String title, String content,
                                   Long courseId, String courseName, String makeupAt,
                                   String readAt, String createdAt) {}

    public record FailedGrade(long studentId, String studentNo, String studentName, int score) {}

    private record CourseContext(String courseName, long teacherId, String termName, String makeupAt) {}

    @Transactional(readOnly = true)
    public List<NotificationView> list(Actor actor) {
        List<?> rows = database.createNativeQuery("""
                SELECT n.id, n.category, n.title, n.content, n.course_id, c.name,
                       DATE_FORMAT(n.makeup_at, '%Y-%m-%d %H:%i:%s'),
                       DATE_FORMAT(n.read_at, '%Y-%m-%d %H:%i:%s'),
                       DATE_FORMAT(n.created_at, '%Y-%m-%d %H:%i:%s')
                  FROM notification n
                  LEFT JOIN course c ON c.id = n.course_id
                 WHERE n.recipient_user_id = :userId
                 ORDER BY n.id DESC
                 LIMIT 100
                """).setParameter("userId", actor.id()).getResultList();
        return rows.stream().map(value -> view((Object[]) value)).toList();
    }

    @Transactional
    public void markRead(Actor actor, long notificationId) {
        int updated = database.createNativeQuery("""
                UPDATE notification SET read_at = CURRENT_TIMESTAMP
                 WHERE id = :notificationId AND recipient_user_id = :userId AND read_at IS NULL
                """).setParameter("notificationId", notificationId).setParameter("userId", actor.id())
                .executeUpdate();
        if (updated > 0) return;

        // 重复已读保持幂等；不存在或属于他人的通知都按不存在处理。
        Number owned = (Number) database.createNativeQuery("""
                SELECT COUNT(*) FROM notification WHERE id = :notificationId AND recipient_user_id = :userId
                """).setParameter("notificationId", notificationId).setParameter("userId", actor.id())
                .getSingleResult();
        if (owned.longValue() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "通知不存在");
        }
    }

    @Transactional
    public int markAllRead(Actor actor) {
        return database.createNativeQuery("""
                UPDATE notification SET read_at = CURRENT_TIMESTAMP
                 WHERE recipient_user_id = :userId AND read_at IS NULL
                """).setParameter("userId", actor.id()).executeUpdate();
    }

    @Transactional
    public int publishCourseNotice(Actor actor, long courseId, String title, String content) {
        actor.requireRole("TEACHER");
        Number exists = (Number) database.createNativeQuery("SELECT COUNT(*) FROM course WHERE id = :courseId")
                .setParameter("courseId", courseId).getSingleResult();
        if (exists.longValue() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "课程不存在");
        }

        List<?> owned = database.createNativeQuery("""
                SELECT name FROM course WHERE id = :courseId AND teacher_id = :teacherId
                """).setParameter("courseId", courseId).setParameter("teacherId", actor.id()).getResultList();
        if (owned.isEmpty()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN_COURSE", "无权向该课程发布通知");
        }

        String dedupeKey = "COURSE_NOTICE:" + courseId + ":" + UUID.randomUUID();
        return database.createNativeQuery("""
                INSERT INTO notification (recipient_user_id, category, title, content, course_id, dedupe_key)
                SELECT s.user_id, 'COURSE_NOTICE', :title, :content, :courseId, :dedupeKey
                  FROM enrollment e
                  JOIN student s ON s.id = e.student_id
                 WHERE e.course_id = :courseId AND e.status = 'ACTIVE'
                ON DUPLICATE KEY UPDATE id = notification.id
                """).setParameter("title", title.trim()).setParameter("content", content.trim())
                .setParameter("courseId", courseId).setParameter("dedupeKey", dedupeKey).executeUpdate();
    }

    /** 与成绩确认共用事务；唯一键保证同一张成绩册的同一学生不重复通知。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendFailedGradeNotifications(long courseId, long sheetId, List<FailedGrade> failures) {
        if (failures.isEmpty()) return;
        CourseContext course = courseContext(courseId);
        String makeup = course.makeupAt() == null ? "补考时间待学院安排"
                : course.termName() + "补考时间：" + course.makeupAt();

        for (FailedGrade failure : failures) {
            String studentContent = "你的《" + course.courseName() + "》课程成绩为 " + failure.score()
                    + " 分，未达到及格要求。" + makeup + "。";
            insertStudentNotification(courseId, sheetId, course.makeupAt(), failure.studentId(), studentContent);

            String teacherContent = "学生 " + failure.studentName() + "（" + failure.studentNo() + "）在《"
                    + course.courseName() + "》课程中成绩为 " + failure.score() + " 分，未达到及格要求。"
                    + makeup + "。";
            insertTeacherNotification(courseId, sheetId, course, failure.studentId(), teacherContent);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyNewAppeal(long courseId, long appealId) {
        database.createNativeQuery("""
                INSERT INTO notification (recipient_user_id, category, title, content, course_id, dedupe_key)
                SELECT teacher_id, 'GRADE_APPEAL', '待核查的成绩异议',
                       CONCAT('《', name, '》收到新的成绩异议，请查看工单并回复。'), id, :dedupeKey
                  FROM course WHERE id = :courseId
                """).setParameter("courseId", courseId)
                .setParameter("dedupeKey", "NEW_APPEAL:" + appealId).executeUpdate();
    }

    /** 成绩异议处理结果通知；每次状态变更都发一条，便于学生查看处理轨迹。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendAppealResult(long studentUserId, long courseId, String title, String content) {
        database.createNativeQuery("""
                INSERT INTO notification (recipient_user_id, category, title, content, course_id, dedupe_key)
                VALUES (:userId, 'GRADE_APPEAL', :title, :content, :courseId, :dedupeKey)
                ON DUPLICATE KEY UPDATE id = notification.id
                """).setParameter("userId", studentUserId).setParameter("title", title)
                .setParameter("content", content).setParameter("courseId", courseId)
                .setParameter("dedupeKey", "GRADE_APPEAL:" + courseId + ":" + studentUserId + ":"
                    + UUID.randomUUID()).executeUpdate();
    }

    private CourseContext courseContext(long courseId) {
        List<?> rows = database.createNativeQuery("""
                SELECT c.name, c.teacher_id, t.name,
                       DATE_FORMAT(t.makeup_at, '%Y-%m-%d %H:%i:%s')
                  FROM course c
                  JOIN academic_term t ON t.id = c.term_id
                 WHERE c.id = :courseId
                """).setParameter("courseId", courseId).getResultList();
        if (rows.isEmpty()) {
            throw new IllegalStateException("课程或学期信息不存在");
        }
        Object[] row = (Object[]) rows.get(0);
        return new CourseContext((String) row[0], ((Number) row[1]).longValue(), (String) row[2], (String) row[3]);
    }

    private void insertStudentNotification(long courseId, long sheetId, String makeupAt,
                                           long studentId, String content) {
        database.createNativeQuery("""
                INSERT INTO notification (recipient_user_id, category, title, content,
                                          course_id, sheet_id, makeup_at, dedupe_key)
                SELECT s.user_id, 'GRADE_FAILED', '课程成绩未及格', :content,
                       :courseId, :sheetId, :makeupAt, :dedupeKey
                  FROM student s WHERE s.id = :studentId
                ON DUPLICATE KEY UPDATE id = notification.id
                """).setParameter("content", content).setParameter("courseId", courseId)
                .setParameter("sheetId", sheetId).setParameter("makeupAt", makeupAt)
                .setParameter("dedupeKey", "GRADE_FAILED:" + sheetId + ":STUDENT:" + studentId)
                .setParameter("studentId", studentId).executeUpdate();
    }

    private void insertTeacherNotification(long courseId, long sheetId, CourseContext course,
                                           long studentId, String content) {
        database.createNativeQuery("""
                INSERT INTO notification (recipient_user_id, category, title, content,
                                          course_id, sheet_id, makeup_at, dedupe_key)
                VALUES (:teacherId, 'GRADE_FAILED', '学生成绩预警', :content,
                        :courseId, :sheetId, :makeupAt, :dedupeKey)
                ON DUPLICATE KEY UPDATE id = notification.id
                """).setParameter("teacherId", course.teacherId()).setParameter("content", content)
                .setParameter("courseId", courseId).setParameter("sheetId", sheetId)
                .setParameter("makeupAt", course.makeupAt())
                .setParameter("dedupeKey", "GRADE_FAILED:" + sheetId + ":TEACHER:" + studentId)
                .executeUpdate();
    }

    private static NotificationView view(Object[] row) {
        return new NotificationView(((Number) row[0]).longValue(), (String) row[1], (String) row[2],
                (String) row[3], row[4] == null ? null : ((Number) row[4]).longValue(), (String) row[5],
                (String) row[6], (String) row[7], (String) row[8]);
    }
}
