package edu.grades.course;

import edu.grades.platform.Actor;
import edu.grades.platform.AcademicMetrics;
import edu.grades.platform.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

@Service
@Transactional(readOnly = true)
public class CourseService {
    private final CourseReadRepository repository;
    private final CourseWriteRepository writes;

    CourseService(CourseReadRepository repository, CourseWriteRepository writes) {
        this.repository = repository;
        this.writes = writes;
    }

    public List<CourseResponses.Summary> listCourses(Actor actor, String rawTermId) {
        actor.requireRole("TEACHER");
        Long termId = rawTermId == null || rawTermId.isBlank() ? null : parseId(rawTermId, "termId");
        return repository.summaries(actor.id(), null, termId);
    }

    public CourseResponses.Detail courseDetail(Actor actor, String rawCourseId) {
        long courseId = requireOwner(actor, rawCourseId);
        var summary = courseSummary(actor.id(), courseId);
        return new CourseResponses.Detail(summary.id(), summary.code(), summary.name(), summary.termId(),
                summary.termName(), summary.credits(), summary.category(), summary.studentCount(), summary.unentered(),
                summary.failed(), summary.allConfirmed(), repository.classes(courseId));
    }

    public List<CourseResponses.Member> listMembers(Actor actor, String rawCourseId, String rawClassId) {
        long courseId = requireOwner(actor, rawCourseId);
        // 成员筛选的参数在完成课程归属校验以后处理。
        Long classId = rawClassId == null || rawClassId.isEmpty() ? null : parseId(rawClassId, "classId");
        return repository.members(courseId, classId);
    }

    public CourseResponses.Stats courseStats(Actor actor, String rawCourseId) {
        long courseId = requireOwner(actor, rawCourseId);
        var summary = courseSummary(actor.id(), courseId);
        return new CourseResponses.Stats(courseId, summary.code(), summary.name(), summary.studentCount(),
                summary.unentered(), summary.failed(), repository.classStats(courseId));
    }

    CourseResponses.Summary courseSummary(long teacherId, long courseId) {
        return repository.summaries(teacherId, courseId, null).stream().findFirst().orElseThrow(CourseService::notFound);
    }

    // 公开给成绩册模块，统一执行教师角色、课程存在性和归属校验。
    public long requireOwner(Actor actor, String rawCourseId) {
        actor.requireRole("TEACHER");
        long courseId = parseId(rawCourseId, "courseId");
        requireMatchingOwner(actor, repository.findOwner(courseId));
        return courseId;
    }

    // 课程成员和成绩写入共用同一把课程锁，并在外层事务内持有直至提交。
    @Transactional(propagation = Propagation.MANDATORY)
    public long requireOwnerForUpdate(Actor actor, String rawCourseId) {
        actor.requireRole("TEACHER");
        long courseId = parseId(rawCourseId, "courseId");
        requireMatchingOwner(actor, writes.findOwnerForUpdate(courseId));
        return courseId;
    }

    private static void requireMatchingOwner(Actor actor, OptionalLong owner) {
        long ownerId = owner.orElseThrow(CourseService::notFound);
        if (ownerId != actor.id()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN_COURSE", "无权操作该课程");
        }
    }

    public List<CourseResponses.StudentCourse> listStudentCourses(Actor actor, String rawTermId) {
        actor.requireRole("STUDENT");
        Long termId = rawTermId == null || rawTermId.isBlank() ? null : parseId(rawTermId, "termId");
        var courses = repository.studentCourses(actor.id(), null, termId);
        // 只把已确认的成绩册传给分数查询；没有已确认课程时不查询成绩表。
        var publishedSheets = courses.stream().map(CourseReadRepository.VisibleCourse::publishedSheetId)
                .filter(id -> id != null).toList();
        var scores = repository.publishedScores(actor.id(), publishedSheets);
        return courses.stream().map(course -> {
            boolean published = course.publishedSheetId() != null;
            var publishedGrade = published ? scores.get(course.publishedSheetId()) : null;
            Integer score = publishedGrade == null ? null : publishedGrade.score();
            return new CourseResponses.StudentCourse(course.id(), course.code(), course.name(), course.termId(),
                    course.termName(), course.credits(), course.category(), course.teacherName(), published, score,
                    publishedGrade == null ? null : publishedGrade.zeroReason(),
                    publishedGrade == null ? null : publishedGrade.regularScore(),
                    publishedGrade == null ? null : publishedGrade.attendanceScore(),
                    publishedGrade == null ? null : publishedGrade.finalScore(),
                    publishedGrade == null ? null : publishedGrade.otherScore(),
                    score == null ? null : AcademicMetrics.gradePoint(score), score != null && score >= 60,
                    score != null && score < 60 ? course.makeupAt() : null);
        }).toList();
    }

    public CourseResponses.StudentGrade studentGrade(Actor actor, String rawCourseId) {
        actor.requireRole("STUDENT");
        long courseId = parseId(rawCourseId, "courseId");
        var course = repository.studentCourses(actor.id(), courseId, null).stream().findFirst()
                .orElseThrow(CourseService::notFound);
        Long sheetId = course.publishedSheetId();
        if (sheetId == null) {
            // 草稿路径直接返回，既不联接也不读取成绩明细。
            return new CourseResponses.StudentGrade(course.id(), course.code(), course.name(), course.termId(),
                    course.termName(), course.credits(), course.category(), false, null, null, null, null, null,
                    null, null, false, null, null);
        }
        var publishedGrade = repository.publishedScores(actor.id(), List.of(sheetId)).get(sheetId);
        Integer score = publishedGrade == null ? null : publishedGrade.score();
        return new CourseResponses.StudentGrade(course.id(), course.code(), course.name(), course.termId(),
                course.termName(), course.credits(), course.category(), true, score,
                publishedGrade == null ? null : publishedGrade.zeroReason(),
                publishedGrade == null ? null : publishedGrade.regularScore(),
                publishedGrade == null ? null : publishedGrade.attendanceScore(),
                publishedGrade == null ? null : publishedGrade.finalScore(),
                publishedGrade == null ? null : publishedGrade.otherScore(),
                score == null ? null : AcademicMetrics.gradePoint(score), score != null && score >= 60,
                course.confirmedAt(), score != null && score < 60 ? course.makeupAt() : null);
    }

    static long parseId(String value, String field) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
                    List.of(Map.of("field", field, "reason", "必须是整数")));
        }
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "资源不存在");
    }
}
