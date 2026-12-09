package edu.grades.course;

import edu.grades.platform.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// 查询入口的 Actor 参数由服务端会话解析，普通查询参数不用于声明身份。
@RestController
@RequestMapping("/api")
public class CourseController {
    private final CourseService courses;
    private final CourseMutationService mutations;

    CourseController(CourseService courses, CourseMutationService mutations) {
        this.courses = courses;
        this.mutations = mutations;
    }

    @GetMapping("/courses")
    public List<CourseResponses.Summary> listCourses(Actor actor,
            @RequestParam(name = "termId", required = false) String termId) {
        return courses.listCourses(actor, termId);
    }

    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponses.Summary createCourse(Actor actor, @RequestBody(required = false) byte[] body) {
        return mutations.createCourse(actor, body);
    }

    @GetMapping("/courses/{courseId}")
    public CourseResponses.Detail courseDetail(Actor actor, @PathVariable("courseId") String courseId) {
        return courses.courseDetail(actor, courseId);
    }

    @PatchMapping("/courses/{courseId}")
    public CourseResponses.Summary updateCourse(Actor actor, @PathVariable("courseId") String courseId,
                                                @RequestBody(required = false) byte[] body) {
        return mutations.updateCourse(actor, courseId, body);
    }

    @GetMapping("/courses/{courseId}/stats")
    public CourseResponses.Stats courseStats(Actor actor, @PathVariable("courseId") String courseId) {
        return courses.courseStats(actor, courseId);
    }

    @GetMapping("/courses/{courseId}/students")
    public List<CourseResponses.Member> listMembers(Actor actor, @PathVariable("courseId") String courseId,
                                                    @RequestParam(name = "classId", required = false) String classId) {
        return courses.listMembers(actor, courseId, classId);
    }

    @PostMapping("/courses/{courseId}/students")
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponses.Member addMember(Actor actor, @PathVariable("courseId") String courseId,
                                            @RequestBody(required = false) byte[] body) {
        return mutations.addMember(actor, courseId, body);
    }

    @PostMapping("/courses/{courseId}/students/batch-by-class")
    public CourseResponses.BatchResult addClass(Actor actor, @PathVariable("courseId") String courseId,
                                               @RequestBody(required = false) byte[] body) {
        return mutations.addClass(actor, courseId, body);
    }

    @DeleteMapping("/courses/{courseId}/students/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(Actor actor, @PathVariable("courseId") String courseId,
                             @PathVariable("studentId") String studentId) {
        mutations.removeMember(actor, courseId, studentId);
    }

    @GetMapping("/student/courses")
    public List<CourseResponses.StudentCourse> listStudentCourses(Actor actor,
            @RequestParam(name = "termId", required = false) String termId) {
        return courses.listStudentCourses(actor, termId);
    }

    @GetMapping("/student/courses/{courseId}/grade")
    public CourseResponses.StudentGrade studentGrade(Actor actor, @PathVariable("courseId") String courseId) {
        return courses.studentGrade(actor, courseId);
    }
}
