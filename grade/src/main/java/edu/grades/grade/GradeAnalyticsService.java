package edu.grades.grade;

import edu.grades.course.CourseService;
import edu.grades.grade.GradeAnalyticsRepository.AuditRow;
import edu.grades.grade.GradeAnalyticsRepository.ClassInfo;
import edu.grades.grade.GradeAnalyticsRepository.CourseInfo;
import edu.grades.grade.GradeAnalyticsRepository.StudentGradeRow;
import edu.grades.grade.GradeAnalyticsRepository.TeacherGradeRow;
import edu.grades.platform.AcademicMetrics;
import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class GradeAnalyticsService {
    private static final List<String> BUCKET_LABELS = List.of("60 分以下", "60–69", "70–79", "80–89", "90–100");

    public record ScoreBucket(String label, int count) {}
    public record ClassAnalysis(long classId, String className, String sheetStatus, int total, int entered,
                                int unentered, int failed, Double average, Double passRate) {}
    public record StudentAnalysis(long studentId, String studentNo, String name, long classId, String className,
                                  Integer score, String sheetStatus, String risk) {}
    public record CourseAnalysis(long courseId, String code, String name, long termId, String termName,
                                 BigDecimal credits, int total, int entered, int unentered,
                                 int failed, int confirmedClasses, int totalClasses, Double average, Double passRate,
                                 Double excellentRate, List<ScoreBucket> distribution, List<ClassAnalysis> classes,
                                 List<StudentAnalysis> students) {}
    public record CourseProgress(long courseId, String code, String name, long termId, String termName,
                                 BigDecimal credits, int total, int entered, int unentered,
                                 int failed, int confirmedClasses, int totalClasses, Double average, Double passRate) {}
    public record Warning(long courseId, String courseCode, String courseName, long classId, String className,
                          long studentId, String studentNo, String name, Integer score, String risk) {}
    public record AuditEntry(long id, String action, String targetType, long targetId, String createdAt) {}
    public record Overview(int courseCount, int studentCount, int total, int entered, int unentered, int failed,
                           int confirmedCourses, Double average, Double passRate, Double excellentRate,
                           List<ScoreBucket> distribution, List<CourseProgress> courses, List<Warning> warnings,
                           List<AuditEntry> recentActivities) {}
    public record Resit(long courseId, String courseCode, String courseName, String termName, Integer score,
                        BigDecimal credits, String makeupAt) {}
    public record StudentOverview(String studentNo, String className, int courseCount, int publishedCount,
                                  BigDecimal registeredCredits, BigDecimal attemptedCredits, BigDecimal earnedCredits,
                                  Double average, Double gpa, int failedCount, List<Resit> resits) {}

    private final GradeAnalyticsRepository repository;
    private final CourseService courseService;

    GradeAnalyticsService(GradeAnalyticsRepository repository, CourseService courseService) {
        this.repository = repository;
        this.courseService = courseService;
    }

    public Overview teacherOverview(Actor actor, String rawTermId) {
        actor.requireRole("TEACHER");
        Long termId = termId(rawTermId);
        List<CourseInfo> infos = repository.teacherCourses(actor.id(), termId);
        List<TeacherGradeRow> rows = repository.teacherGrades(actor.id(), null, termId);
        Map<Long, List<TeacherGradeRow>> byCourse = rows.stream().collect(Collectors.groupingBy(
            TeacherGradeRow::courseId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<ClassInfo>> classesByCourse = repository.teacherClasses(actor.id(), null).stream()
            .collect(Collectors.groupingBy(ClassInfo::courseId, LinkedHashMap::new, Collectors.toList()));
        List<CourseAnalysis> analyses = infos.stream().map(info -> analyze(info, byCourse.getOrDefault(info.id(), List.of()),
            classesByCourse.getOrDefault(info.id(), List.of()))).toList();
        List<CourseProgress> progress = analyses.stream().map(course -> new CourseProgress(course.courseId(),
            course.code(), course.name(), course.termId(), course.termName(), course.credits(), course.total(),
            course.entered(), course.unentered(), course.failed(),
            course.confirmedClasses(), course.totalClasses(), course.average(), course.passRate())).toList();
        Stats stats = stats(rows);
        int students = (int) rows.stream().map(TeacherGradeRow::studentId).distinct().count();
        int confirmedCourses = (int) analyses.stream().filter(course -> course.totalClasses() > 0
            && course.confirmedClasses() == course.totalClasses()).count();
        List<Warning> warnings = rows.stream().filter(row -> score(row.score()) == null || score(row.score()) < 60)
            .sorted(Comparator.comparing((TeacherGradeRow row) -> score(row.score()) != null)
                .thenComparing(row -> score(row.score()) == null ? 0 : score(row.score())))
            .map(GradeAnalyticsService::warning).toList();
        return new Overview(infos.size(), students, rows.size(), stats.entered(), stats.unentered(), stats.failed(),
            confirmedCourses, stats.average(), stats.passRate(), stats.excellentRate(), distribution(rows), progress,
            warnings, auditLogs(actor, 8));
    }

    public CourseAnalysis courseAnalysis(Actor actor, String rawCourseId) {
        long courseId = courseService.requireOwner(actor, rawCourseId);
        return analyze(repository.course(courseId), repository.teacherGrades(actor.id(), courseId, null),
            repository.teacherClasses(actor.id(), courseId));
    }

    public List<AuditEntry> auditLogs(Actor actor, int limit) {
        actor.requireRole("TEACHER");
        return repository.auditLogs(actor.id(), limit).stream().map(GradeAnalyticsService::auditEntry).toList();
    }

    public byte[] teacherCsv(Actor actor, String rawCourseId) {
        long courseId = courseService.requireOwner(actor, rawCourseId);
        StringBuilder csv = new StringBuilder("课程代码,课程名称,班级,学号,姓名,成绩,成绩册状态\r\n");
        for (TeacherGradeRow row : repository.teacherGrades(actor.id(), courseId, null)) {
            append(csv, row.courseCode(), row.courseName(), row.className(), row.studentNo(), row.studentName(),
                score(row.score()), "CONFIRMED".equals(row.sheetStatus()) ? "已确认" : "草稿");
        }
        return withBom(csv);
    }

    public byte[] studentCsv(Actor actor, String rawTermId) {
        actor.requireRole("STUDENT");
        StringBuilder csv = new StringBuilder("学期,课程代码,课程名称,任课教师,学分,成绩,单科绩点,获得学分,是否及格,补考时间,公布时间\r\n");
        for (StudentGradeRow row : repository.studentGrades(actor.id(), termId(rawTermId))) {
            Integer score = score(row.score());
            append(csv, row.termName(), row.courseCode(), row.courseName(), row.teacherName(), row.credits(), score,
                score == null ? null : AcademicMetrics.gradePoint(score), score != null && score >= 60 ? row.credits() : BigDecimal.ZERO,
                score == null ? "" : score < 60 ? "未及格" : "及格", score != null && score < 60 ? row.makeupAt() : null,
                row.confirmedAt());
        }
        return withBom(csv);
    }

    public StudentOverview studentOverview(Actor actor, String rawTermId) {
        actor.requireRole("STUDENT");
        Long termId = termId(rawTermId);
        var courses = repository.studentCourses(actor.id(), termId);
        var grades = repository.studentGrades(actor.id(), termId).stream()
            .filter(row -> score(row.score()) != null).toList();
        List<AcademicMetrics.Entry> entries = grades.stream()
            .map(row -> new AcademicMetrics.Entry(score(row.score()), row.credits())).toList();
        BigDecimal registered = courses.stream().map(GradeAnalyticsRepository.StudentCourseInfo::credits)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal attempted = entries.stream().map(AcademicMetrics.Entry::credits).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal earned = grades.stream().filter(row -> score(row.score()) >= 60)
            .map(StudentGradeRow::credits).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Resit> resits = grades.stream().filter(row -> score(row.score()) < 60)
            .map(row -> new Resit(row.courseId(), row.courseCode(), row.courseName(), row.termName(),
                score(row.score()), row.credits(), row.makeupAt())).toList();
        var identity = repository.studentIdentity(actor.id()).orElse(new GradeAnalyticsRepository.StudentIdentity("", ""));
        return new StudentOverview(identity.studentNo(), identity.className(), courses.size(), grades.size(), registered,
            attempted, earned, AcademicMetrics.weightedAverage(entries), AcademicMetrics.gpa(entries), resits.size(),
            resits);
    }

    private static Long termId(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            long value = Long.parseLong(raw);
            if (value > 0) return value;
        } catch (NumberFormatException ignored) {}
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "学期编号格式不正确");
    }

    private CourseAnalysis analyze(CourseInfo info, List<TeacherGradeRow> rows, List<ClassInfo> classRows) {
        Stats stats = stats(rows);
        Map<Long, List<TeacherGradeRow>> byClass = rows.stream().collect(Collectors.groupingBy(
            TeacherGradeRow::classId, LinkedHashMap::new, Collectors.toList()));
        List<ClassAnalysis> classes = classRows.stream().map(classInfo -> {
            List<TeacherGradeRow> items = byClass.getOrDefault(classInfo.classId(), List.of());
            Stats classStats = stats(items);
            return new ClassAnalysis(classInfo.classId(), classInfo.className(), classInfo.sheetStatus(), items.size(),
                classStats.entered(), classStats.unentered(), classStats.failed(), classStats.average(), classStats.passRate());
        }).toList();
        int confirmed = (int) classes.stream().filter(item -> "CONFIRMED".equals(item.sheetStatus())).count();
        List<StudentAnalysis> students = rows.stream().map(row -> new StudentAnalysis(row.studentId(), row.studentNo(),
            row.studentName(), row.classId(), row.className(), score(row.score()), row.sheetStatus(), risk(row.score())))
            .toList();
        return new CourseAnalysis(info.id(), info.code(), info.name(), info.termId(), info.termName(), info.credits(),
            rows.size(), stats.entered(), stats.unentered(),
            stats.failed(), confirmed, classes.size(), stats.average(), stats.passRate(), stats.excellentRate(),
            distribution(rows), classes, students);
    }

    private static Stats stats(List<TeacherGradeRow> rows) {
        List<Integer> scores = rows.stream().map(row -> score(row.score())).filter(Objects::nonNull).toList();
        int failed = (int) scores.stream().filter(value -> value < 60).count();
        int excellent = (int) scores.stream().filter(value -> value >= 90).count();
        return new Stats(scores.size(), rows.size() - scores.size(), failed, average(scores),
            rate(scores.size() - failed, scores.size()), rate(excellent, scores.size()));
    }

    private static List<ScoreBucket> distribution(List<TeacherGradeRow> rows) {
        int[] counts = new int[5];
        rows.stream().map(row -> score(row.score())).filter(Objects::nonNull).forEach(score -> {
            int index = score < 60 ? 0 : score >= 90 ? 4 : (score - 60) / 10 + 1;
            counts[index]++;
        });
        List<ScoreBucket> result = new ArrayList<>();
        for (int index = 0; index < counts.length; index++) result.add(new ScoreBucket(BUCKET_LABELS.get(index), counts[index]));
        return result;
    }

    private static Double average(List<Integer> scores) {
        return scores.isEmpty() ? null : BigDecimal.valueOf(scores.stream().mapToInt(Integer::intValue).average().orElse(0))
            .setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static Double rate(int numerator, int denominator) {
        return denominator == 0 ? null : BigDecimal.valueOf(numerator * 100.0 / denominator)
            .setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static Integer score(BigDecimal score) {
        return score == null ? null : score.intValue();
    }

    private static String risk(BigDecimal score) {
        Integer value = score(score);
        return value == null ? "MISSING" : value < 60 ? "FAILED" : "NONE";
    }

    private static Warning warning(TeacherGradeRow row) {
        return new Warning(row.courseId(), row.courseCode(), row.courseName(), row.classId(), row.className(),
            row.studentId(), row.studentNo(), row.studentName(), score(row.score()), risk(row.score()));
    }

    private static AuditEntry auditEntry(AuditRow row) {
        return new AuditEntry(row.id(), row.action(), row.targetType(), row.targetId(), row.createdAt());
    }

    private static byte[] withBom(StringBuilder csv) {
        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[body.length + 3];
        result[0] = (byte) 0xEF;
        result[1] = (byte) 0xBB;
        result[2] = (byte) 0xBF;
        System.arraycopy(body, 0, result, 3, body.length);
        return result;
    }

    private static void append(StringBuilder csv, Object... values) {
        for (Object value : values) {
            String text = value == null ? "" : value.toString();
            String firstVisible = value instanceof String ? text.stripLeading() : "";
            if (!firstVisible.isEmpty() && "=+-@\t\r".indexOf(firstVisible.charAt(0)) >= 0) {
                text = "'" + text;
            }
            csv.append('"').append(text.replace("\"", "\"\"")).append("\",");
        }
        csv.setLength(csv.length() - 1);
        csv.append("\r\n");
    }

    private record Stats(int entered, int unentered, int failed, Double average, Double passRate, Double excellentRate) {}
}
