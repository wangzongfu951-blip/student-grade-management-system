package edu.grades.grade;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.grades.course.CourseService;
import edu.grades.identity.NotificationService;
import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 学生提交成绩异议，任课教师处理并反馈结果。 */
@Service
public class GradeAppealService {
    public record AppealView(long id, long courseId, String courseCode, String courseName, String termName,
                             String studentName, String studentNo, Integer score, String reason, String status,
                             String reply, String createdAt, String handledAt, int revision) {}

    private static final Set<String> HANDLED_STATUSES = Set.of("PROCESSING", "RESOLVED", "REJECTED");

    private final GradeAppealRepository appeals;
    private final CourseService courses;
    private final NotificationService notifications;
    private final ObjectMapper json;

    GradeAppealService(GradeAppealRepository appeals, CourseService courses,
                       NotificationService notifications, ObjectMapper json) {
        this.appeals = appeals;
        this.courses = courses;
        this.notifications = notifications;
        this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppealView create(Actor actor, byte[] body) {
        actor.requireRole("STUDENT");
        JsonNode request = parse(body);
        long courseId = requireLong(request, "courseId");
        String reason = requireText(request, "reason", 5, 500);
        var target = appeals.studentTarget(actor.id(), courseId)
            .filter(item -> item.score() != null)
            .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "APPEAL_NOT_ELIGIBLE",
                "仅可对已公布的本人成绩提交异议"));
        long appealId;
        try {
            appealId = appeals.insert(courseId, target.studentId(), target.sheetId(), target.score(), reason);
        } catch (DuplicateKeyException duplicate) {
            throw new ApiException(HttpStatus.CONFLICT, "APPEAL_DUPLICATE", "该课程已有未结案的异议");
        }
        notifications.notifyNewAppeal(courseId, appealId);
        return appeals.view(appealId).orElseThrow(GradeAppealService::notFound);
    }

    @Transactional(readOnly = true)
    public List<AppealView> listMine(Actor actor, String rawCourseId) {
        actor.requireRole("STUDENT");
        return appeals.forStudent(actor.id(), optionalId(rawCourseId, "courseId"));
    }

    @Transactional(readOnly = true)
    public List<AppealView> listForTeacher(Actor actor, String rawCourseId, String rawStatus) {
        actor.requireRole("TEACHER");
        String status = rawStatus == null || rawStatus.isBlank() ? null : rawStatus.strip().toUpperCase(java.util.Locale.ROOT);
        if (status != null && !Set.of("PENDING", "PROCESSING", "RESOLVED", "REJECTED").contains(status)) {
            throw validation("status", "须为 PENDING、PROCESSING、RESOLVED 或 REJECTED");
        }
        return appeals.forTeacher(actor.id(), optionalId(rawCourseId, "courseId"), status);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppealView handle(Actor actor, String rawAppealId, byte[] body) {
        actor.requireRole("TEACHER");
        long appealId = parseId(rawAppealId);
        var appeal = appeals.find(appealId).orElseThrow(GradeAppealService::notFound);
        // 归属校验放在读取工单之后，避免通过工单编号探测他人课程。
        courses.requireOwner(actor, Long.toString(appeal.courseId()));
        if (!"PENDING".equals(appeal.status()) && !"PROCESSING".equals(appeal.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "APPEAL_CLOSED", "该异议已处理完毕，不能再次修改");
        }
        JsonNode request = parse(body);
        String status = requireText(request, "status", 1, 16).toUpperCase(java.util.Locale.ROOT);
        if (!HANDLED_STATUSES.contains(status)) {
            throw validation("status", "须为 PROCESSING、RESOLVED 或 REJECTED");
        }
        String reply = optionalText(request, "reply", 500);
        if (!"PROCESSING".equals(status) && reply == null) {
            throw validation("reply", "处理结果必须填写回复说明");
        }
        JsonNode expected = request.get("expectedRevision");
        if (expected != null && (!expected.isIntegralNumber() || !expected.canConvertToInt() || expected.intValue() < 0)) {
            throw validation("expectedRevision", "工单版本须为非负整数");
        }
        // 兼容旧客户端的首次提交。再次处理必须基于读取到的版本。
        int revision = expected == null ? 0 : expected.intValue();
        if (revision != appeal.revision() || !appeals.handle(appeal, status, reply, actor.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "APPEAL_VERSION_CONFLICT", "工单已更新，请刷新核对后再提交");
        }
        notifications.sendAppealResult(appeal.studentUserId(), appeal.courseId(),
            statusLabel(status), replyContent(appeal.courseName(), status, reply));
        return appeals.view(appealId).orElseThrow(GradeAppealService::notFound);
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "PROCESSING" -> "成绩异议正在处理";
            case "RESOLVED" -> "成绩异议已核查";
            default -> "成绩异议结果已反馈";
        };
    }

    private static String replyContent(String courseName, String status, String reply) {
        String head = "《" + courseName + "》的成绩异议";
        String tail = reply == null ? "，教师正在核对成绩，请耐心等待。" : "处理说明：" + reply;
        return switch (status) {
            case "PROCESSING" -> head + "已受理" + tail;
            case "RESOLVED" -> head + "已核查，成绩册仍为原公布分数。确需更正请按学校流程办理。" + tail;
            default -> head + "经核对维持原成绩" + tail;
        };
    }

    private JsonNode parse(byte[] body) {
        if (body != null) {
            try {
                JsonNode request = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(body);
                if (request != null && request.isObject()) return request;
            } catch (IOException ignored) {
                // 统一返回字段校验错误，不回显原始请求内容。
            }
        }
        throw validation("body", "必须是有效的 JSON 对象");
    }

    private static long requireLong(JsonNode data, String field) {
        JsonNode value = data.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw validation(field, "必须是正整数");
        }
        return value.longValue();
    }

    private static String requireText(JsonNode data, String field, int min, int max) {
        String value = optionalText(data, field, max);
        if (value == null || value.length() < min) throw validation(field, "至少填写 " + min + " 个字符");
        return value;
    }

    private static String optionalText(JsonNode data, String field, int max) {
        JsonNode value = data.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw validation(field, "必须是字符串");
        String text = value.textValue().strip();
        if (text.isEmpty()) return null;
        if (text.length() > max) throw validation(field, "最多 " + max + " 个字符");
        return text;
    }

    private static Long optionalId(String raw, String field) {
        return raw == null || raw.isBlank() ? null : parseId(raw);
    }

    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ignored) {
            throw validation("id", "必须是整数");
        }
    }

    private static ApiException validation(String field, String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
            List.of(Map.of("field", field, "reason", reason)));
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "异议工单不存在");
    }
}
