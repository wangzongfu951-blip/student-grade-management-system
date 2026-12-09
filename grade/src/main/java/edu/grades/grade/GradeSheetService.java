package edu.grades.grade;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.grades.course.CourseService;
import edu.grades.grade.GradeSheetRepository.GradeUpdate;
import edu.grades.grade.GradeSheetRepository.Member;
import edu.grades.grade.GradeSheetRepository.Sheet;
import edu.grades.identity.NotificationService;
import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import edu.grades.roster.RosterService;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeSheetService {
    private static final ZoneId SCHOOL_TIME_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CONFIRM_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> ZERO_REASONS = Set.of("ABSENT", "LEAVE", "EARLY_LEAVE", "OTHER");
    /** 总成绩权重：平时 30%、考勤 10%、期末 50%、其他 10%。 */
    static final int WEIGHT_REGULAR = 30;
    static final int WEIGHT_ATTENDANCE = 10;
    static final int WEIGHT_FINAL = 50;
    static final int WEIGHT_OTHER = 10;

    public record GradeRow(long studentId, String studentNo, String name, Integer score, String zeroReason,
                           Integer regularScore, Integer attendanceScore, Integer finalScore, Integer otherScore) {}
    public record Summary(int total, int entered, int unentered) {}
    public record SheetResponse(long courseId, long classId, String className, String status,
                                int version, List<GradeRow> rows, Summary summary) {}
    public record SaveResult(int version, int saved, int empty, int total) {}
    public record ConfirmResult(String status, int version, String confirmedAt) {}

    private final CourseService courses;
    private final GradeSheetRepository sheets;
    private final RosterService roster;
    private final NotificationService notifications;
    private final ObjectMapper json;

    GradeSheetService(CourseService courses, GradeSheetRepository sheets, RosterService roster,
                      NotificationService notifications, ObjectMapper json) {
        this.courses = courses;
        this.sheets = sheets;
        this.roster = roster;
        this.notifications = notifications;
        this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SheetResponse getSheet(Actor actor, String rawCourseId, String rawClassId) {
        // 先鉴权，再解析班级号和加载成员。
        long courseId = courses.requireOwner(actor, rawCourseId);
        long classId = parseClassId(rawClassId);
        String name = groupName(courseId, classId);
        sheets.createIfMissing(courseId, classId);
        var sheet = sheets.lockSheet(courseId, classId);
        var rows = sheets.members(courseId, classId, sheet.id()).stream()
            .map(member -> new GradeRow(member.studentId(), member.studentNo(), member.name(),
                validScore(member.score()) ? member.score().intValue() : null, member.zeroReason(),
                intOrNull(member.regularScore()), intOrNull(member.attendanceScore()),
                intOrNull(member.finalScore()), intOrNull(member.otherScore())))
            .toList();
        int entered = (int) rows.stream().filter(row -> row.score() != null).count();
        return new SheetResponse(courseId, classId, name, sheet.status(), sheet.version(), rows,
            new Summary(rows.size(), entered, rows.size() - entered));
    }

    /** 草稿只修改提交的成绩。课程锁与成员变动共用，避免校验后的名单再变动。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SaveResult save(Actor actor, String rawCourseId, String rawClassId, byte[] body) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        long classId = parseClassId(rawClassId);
        groupName(courseId, classId);
        JsonNode request = parseBody(body);
        int expectedVersion = version(request);
        if (!request.path("items").isArray()) {
            throw validation("items", "必须是数组");
        }

        // 先收集所有错误，验证失败时事务不会提交任何一行或版本更新。
        Sheet sheet = trackedSheet(courseId, classId);
        List<Member> members = sheets.members(courseId, classId, sheet.id());
        Map<Long, Member> memberById = members.stream().collect(Collectors.toMap(Member::studentId, Function.identity()));
        List<GradeUpdate> updates = collectUpdates(request.get("items"), memberById);
        requireDraft(sheet);
        if (sheet.version() != expectedVersion) {
            var changed = updates.stream().filter(update -> !matches(memberById.get(update.studentId()).score(), update.score()))
                .map(update -> memberById.get(update.studentId()).studentNo()).sorted().limit(20).toList();
            throw versionConflict(sheet, changed);
        }
        sheets.save(sheet.id(), actor.id(), updates);
        int empty = (int) updates.stream().filter(update -> update.score() == null).count();
        return new SaveResult(sheet.version() + 1, updates.size() - empty, empty, members.size());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConfirmResult confirm(Actor actor, String rawCourseId, String rawClassId, byte[] body) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        long classId = parseClassId(rawClassId);
        return confirmLocked(actor, courseId, classId, version(parseBody(body)));
    }

    /** 初次装入的已公布样例经过与页面相同的确认逻辑。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(Actor actor, long courseId, long classId, int expectedVersion) {
        courses.requireOwnerForUpdate(actor, Long.toString(courseId));
        confirmLocked(actor, courseId, classId, expectedVersion);
    }

    private ConfirmResult confirmLocked(Actor actor, long courseId, long classId, int expectedVersion) {
        // 与删除班级共用班级锁。软删除的历史草稿仍可查看。
        roster.lockActiveClass(classId).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "班级不存在或已删除"));
        Sheet sheet = trackedSheet(courseId, classId);
        requireDraft(sheet);
        if (sheet.version() != expectedVersion) {
            throw versionConflict(sheet, List.of());
        }
        List<Member> members = sheets.members(courseId, classId, sheet.id());
        if (members.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "SHEET_EMPTY", "该班没有成员，不能确认");
        }
        var incomplete = members.stream().filter(member -> !validScore(member.score())).map(this::gradeIssue).toList();
        if (!incomplete.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "SHEET_INCOMPLETE",
                "还有 " + incomplete.size() + " 名学生的成绩未录入或无效，无法最终确认", incomplete);
        }
        // 0 分必须说明原因，避免公布后无法解释；草稿阶段允许暂缺。
        var missingReasons = members.stream()
            .filter(member -> member.score().signum() == 0 && member.zeroReason() == null)
            .map(this::zeroReasonIssue).toList();
        if (!missingReasons.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "SHEET_ZERO_REASON_MISSING",
                "还有 " + missingReasons.size() + " 名 0 分学生未选择原因，无法最终确认", missingReasons);
        }
        LocalDateTime confirmedAt = LocalDateTime.now(SCHOOL_TIME_ZONE).withNano(0);
        sheets.confirm(sheet.id(), actor.id(), confirmedAt);
        var failures = members.stream().filter(member -> member.score().compareTo(BigDecimal.valueOf(60)) < 0)
            .map(member -> new NotificationService.FailedGrade(member.studentId(), member.studentNo(), member.name(),
                member.score().intValue()))
            .toList();
        notifications.sendFailedGradeNotifications(courseId, sheet.id(), failures);
        return new ConfirmResult("CONFIRMED", sheet.version() + 1, confirmedAt.format(CONFIRM_TIME));
    }

    private Sheet trackedSheet(long courseId, long classId) {
        sheets.createIfMissing(courseId, classId);
        return sheets.lockSheet(courseId, classId);
    }

    private static void requireDraft(Sheet sheet) {
        if ("CONFIRMED".equals(sheet.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "SHEET_CONFIRMED", "该班成绩已确认，不可修改");
        }
    }

    private static ApiException versionConflict(Sheet sheet, List<String> changedStudents) {
        return new ApiException(HttpStatus.CONFLICT, "SHEET_VERSION_CONFLICT", "该班成绩已被更新，请刷新后重新提交",
            List.of(Map.of("currentVersion", sheet.version(), "changedStudents", changedStudents)));
    }

    private List<GradeUpdate> collectUpdates(JsonNode items, Map<Long, Member> members) {
        List<GradeUpdate> updates = new ArrayList<>();
        List<Map<String, Object>> invalid = new ArrayList<>();
        var seen = new HashSet<Long>();
        for (JsonNode item : items) {
            JsonNode id = item.path("studentId");
            JsonNode score = item.path("score");
            boolean hasComponent = item.hasNonNull("regularScore") || item.hasNonNull("attendanceScore")
                || item.hasNonNull("finalScore") || item.hasNonNull("otherScore");
            if (!id.isIntegralNumber() || !id.canConvertToLong() || (score.isMissingNode() && !hasComponent)) {
                throw validation("items", "每项必须包含整数 studentId，以及 score 或分项成绩");
            }
            JsonNode rawScore = score.isMissingNode() ? com.fasterxml.jackson.databind.node.NullNode.getInstance() : score;
            Member member = members.get(id.longValue());
            if (member == null || !seen.add(id.longValue())) {
                throw validation("studentId", "学生必须属于该班成绩册，且每次最多提交一次");
            }
            String zeroReason = zeroReason(item.path("zeroReason"));
            Integer regular = component(item, "regularScore");
            Integer attendance = component(item, "attendanceScore");
            Integer finalScore = component(item, "finalScore");
            Integer other = component(item, "otherScore");
            Integer total = weightedTotal(regular, attendance, finalScore, other);
            if (total == null && rawScore.isNull()) {
                // 未录入任何分项也未给出总成绩时，视为清空该行。
                updates.add(new GradeUpdate(member.studentId(), null, null, null, null, null, null));
                continue;
            }
            if (total == null) {
                if (!rawScore.isIntegralNumber() || !rawScore.canConvertToInt()
                    || rawScore.intValue() < 0 || rawScore.intValue() > 100) {
                    invalid.add(Map.of("studentId", member.studentId(), "studentNo", member.studentNo(),
                        "name", member.name(), "value", rawScore));
                    continue;
                }
                total = rawScore.intValue();
            }
            if (total != 0 && zeroReason != null) {
                throw validation("zeroReason", "只有 0 分才需要填写原因");
            }
            updates.add(new GradeUpdate(member.studentId(), total, total == 0 ? zeroReason : null,
                regular, attendance, finalScore, other));
        }
        if (!invalid.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_OUT_OF_RANGE", "成绩须为 0—100 的整数", invalid);
        }
        return updates;
    }

    private JsonNode parseBody(byte[] body) {
        if (body != null) {
            try {
                JsonNode request = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(body);
                if (request != null && request.isObject()) {
                    return request;
                }
            } catch (IOException ignored) {
                // 统一返回字段校验错误，不返回原始请求内容。
            }
        }
        throw validation("body", "必须是有效的 JSON 对象");
    }

    private static int version(JsonNode request) {
        JsonNode value = request.path("expectedVersion");
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw validation("expectedVersion", "必须为非负整数");
        }
        return value.intValue();
    }

    private static ApiException validation(String field, String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
            List.of(Map.of("field", field, "reason", reason)));
    }

    private String groupName(long courseId, long classId) {
        return sheets.findGroupName(courseId, classId).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "课程分组不存在"));
    }

    private static long parseClassId(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "班级编号格式不正确");
        }
    }

    private Map<String, Object> gradeIssue(Member member) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("studentNo", member.studentNo());
        issue.put("name", member.name());
        issue.put("reason", member.score() == null ? "NOT_ENTERED" : "INVALID");
        if (member.score() != null) {
            issue.put("value", member.score());
        }
        return issue;
    }

    private Map<String, Object> zeroReasonIssue(Member member) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("studentNo", member.studentNo());
        issue.put("name", member.name());
        issue.put("reason", "ZERO_REASON_MISSING");
        issue.put("value", member.score());
        return issue;
    }

    private static String zeroReason(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        if (!node.isTextual() || !ZERO_REASONS.contains(node.textValue())) {
            throw validation("zeroReason", "须为 ABSENT、LEAVE、EARLY_LEAVE 或 OTHER");
        }
        return node.textValue();
    }

    private static Integer component(JsonNode item, String field) {
        JsonNode value = item.path(field);
        if (value.isMissingNode() || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToInt()
            || value.intValue() < 0 || value.intValue() > 100) {
            throw validation(field, "分项成绩须为 0—100 的整数");
        }
        return value.intValue();
    }

    /** 按已录入分项的权重折算总成绩，未录入的项不参与分母。 */
    static Integer weightedTotal(Integer regular, Integer attendance, Integer finalScore, Integer other) {
        int weightSum = 0;
        double weighted = 0;
        if (regular != null) { weightSum += WEIGHT_REGULAR; weighted += regular * WEIGHT_REGULAR; }
        if (attendance != null) { weightSum += WEIGHT_ATTENDANCE; weighted += attendance * WEIGHT_ATTENDANCE; }
        if (finalScore != null) { weightSum += WEIGHT_FINAL; weighted += finalScore * WEIGHT_FINAL; }
        if (other != null) { weightSum += WEIGHT_OTHER; weighted += other * WEIGHT_OTHER; }
        return weightSum == 0 ? null : (int) Math.round(weighted / weightSum);
    }

    private static Integer intOrNull(BigDecimal value) {
        return value == null ? null : value.intValue();
    }

    private static boolean validScore(BigDecimal score) {
        return score != null && score.signum() >= 0 && score.compareTo(BigDecimal.valueOf(100)) <= 0
            && score.stripTrailingZeros().scale() <= 0;
    }

    private static boolean matches(BigDecimal stored, Integer submitted) {
        return submitted == null ? stored == null
            : stored != null && stored.compareTo(BigDecimal.valueOf(submitted)) == 0;
    }
}
