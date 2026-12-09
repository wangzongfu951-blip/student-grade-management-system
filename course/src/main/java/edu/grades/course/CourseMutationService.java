package edu.grades.course;

import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import edu.grades.roster.RosterService;
import edu.grades.roster.RosterService.StudentReference;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 课程和成员写入均在单个事务内检查权限与业务规则。 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
class CourseMutationService {
    private final CourseService courses;
    private final CourseRequests requests;
    private final CourseWriteRepository writes;
    private final RosterService roster;

    CourseMutationService(CourseService courses, CourseRequests requests, CourseWriteRepository writes,
                          RosterService roster) {
        this.courses = courses;
        this.requests = requests;
        this.writes = writes;
        this.roster = roster;
    }

    public CourseResponses.Summary createCourse(Actor actor, byte[] body) {
        actor.requireRole("TEACHER");
        var input = requests.newCourse(body);
        long courseId;
        try {
            courseId = writes.insertCourse(actor.id(), input.code(), input.name(), input.termId(), input.credits(),
                input.category());
        } catch (DataIntegrityViolationException error) {
            throw translateCourseCodeConflict(error);
        }
        return courses.courseSummary(actor.id(), courseId);
    }

    public CourseResponses.Summary updateCourse(Actor actor, String rawCourseId, byte[] body) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        var input = requests.editCourse(body);
        if (input.code() != null || input.name() != null || input.termId() != null || input.credits() != null
            || input.category() != null) {
            try {
                writes.updateCourse(courseId, input.code(), input.name(), input.termId(), input.credits(),
                    input.category());
            } catch (DataIntegrityViolationException error) {
                throw translateCourseCodeConflict(error);
            }
        }
        return courses.courseSummary(actor.id(), courseId);
    }

    public CourseResponses.Member addMember(Actor actor, String rawCourseId, byte[] body) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        String studentNo = requests.studentNo(body);
        var student = roster.findStudentForEnrollment(studentNo).orElseThrow(CourseService::notFound);
        var enrollment = writes.enrollment(courseId, student.id()).orElse(null);
        if (enrollment != null && enrollment.active()) {
            throw new ApiException(HttpStatus.CONFLICT, "ENROLLMENT_DUPLICATE", "该学生已加入本课程");
        }
        Long classId = student.classId();
        if (classId == null) throw studentWithoutClass();
        String className = roster.lockActiveClass(classId).orElseThrow(CourseMutationService::studentWithoutClass);
        requireDraftGroup(courseId, classId, "加入");

        writes.ensureCourseClass(courseId, classId);
        writes.activate(courseId, classId, student.id(), enrollment);
        return new CourseResponses.Member(student.id(), student.studentNo(), student.name(), classId, className,
            null, null, null, null, null, null);
    }

    public CourseResponses.BatchResult addClass(Actor actor, String rawCourseId, byte[] body) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        long classId = requests.classId(body);
        roster.lockActiveClass(classId).orElseThrow(CourseService::notFound);
        var students = roster.listClassStudentsForEnrollment(classId);
        if (students.isEmpty()) return new CourseResponses.BatchResult(0, 0, List.of(), 0);

        var previous = writes.enrollments(courseId);
        List<CourseResponses.SkippedStudent> skipped = new ArrayList<>();
        List<StudentReference> additions = new ArrayList<>();
        for (var student : students) {
            var enrollment = previous.get(student.id());
            if (enrollment != null && enrollment.active()) {
                skipped.add(new CourseResponses.SkippedStudent(student.studentNo(), student.name(), "ALREADY_ENROLLED"));
            } else {
                additions.add(student);
            }
        }
        // 整组已确认时仍可报告重复成员，但任何实际新增须使该请求返回冲突。
        if (!additions.isEmpty()) {
            requireDraftGroup(courseId, classId, "加入");
            writes.ensureCourseClass(courseId, classId);
            for (var student : additions) {
                writes.activate(courseId, classId, student.id(), previous.get(student.id()));
            }
        }
        return new CourseResponses.BatchResult(additions.size(), skipped.size(), List.copyOf(skipped), students.size());
    }

    public void removeMember(Actor actor, String rawCourseId, String rawStudentId) {
        long courseId = courses.requireOwnerForUpdate(actor, rawCourseId);
        long studentId = CourseService.parseId(rawStudentId, "studentId");
        var enrollment = writes.enrollment(courseId, studentId).filter(CourseWriteRepository.Enrollment::active)
                .orElseThrow(CourseService::notFound);
        requireDraftGroup(courseId, enrollment.classId(), "移出");
        if (writes.hasScore(courseId, enrollment)) {
            throw new ApiException(HttpStatus.CONFLICT, "VALIDATION_FAILED", "该成员已有草稿成绩，请先清空并暂存",
                    List.of(Map.of("field", "score", "studentId", studentId)));
        }
        writes.remove(courseId, enrollment, actor.id());
    }

    private void requireDraftGroup(long courseId, long classId, String action) {
        if (writes.isConfirmed(courseId, classId)) {
            throw new ApiException(HttpStatus.CONFLICT, "SHEET_CONFIRMED", "该班成绩已确认，不能" + action + "成员",
                    List.of(Map.of("field", "classId", "value", classId)));
        }
    }

    private static ApiException studentWithoutClass() {
        return new ApiException(HttpStatus.CONFLICT, "STUDENT_WITHOUT_CLASS", "该学生没有班级，不能加入课程");
    }

    private static RuntimeException translateCourseCodeConflict(DataIntegrityViolationException error) {
        // MySQL 唯一键是并发创建与修改之间的最终裁决，其他数据库错误保留原类型。
        if (error.getMostSpecificCause() instanceof SQLException failure) {
            if (failure.getErrorCode() == 1062) {
                return new ApiException(HttpStatus.CONFLICT, "COURSE_CODE_DUPLICATE", "课程代码已存在");
            }
            if (failure.getErrorCode() == 1452) {
                return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "所选学期不存在",
                    List.of(Map.of("field", "termId", "reason", "学期不存在")));
            }
        }
        return error;
    }
}
