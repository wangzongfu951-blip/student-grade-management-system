package edu.grades.grade;

import edu.grades.platform.Actor;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class GradeAnalyticsController {
    private final GradeAnalyticsService analytics;

    GradeAnalyticsController(GradeAnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/teacher/overview")
    public GradeAnalyticsService.Overview teacherOverview(Actor actor,
            @RequestParam(name = "termId", required = false) String termId) {
        return analytics.teacherOverview(actor, termId);
    }

    @GetMapping("/courses/{courseId}/analytics")
    public GradeAnalyticsService.CourseAnalysis courseAnalysis(Actor actor, @PathVariable String courseId) {
        return analytics.courseAnalysis(actor, courseId);
    }

    @GetMapping("/teacher/audit-logs")
    public List<GradeAnalyticsService.AuditEntry> auditLogs(Actor actor) {
        return analytics.auditLogs(actor, 100);
    }

    @GetMapping("/courses/{courseId}/grades/export")
    public ResponseEntity<byte[]> exportCourse(Actor actor, @PathVariable String courseId) {
        return csv("course-" + courseId + "-grades.csv", analytics.teacherCsv(actor, courseId));
    }

    @GetMapping("/student/overview")
    public GradeAnalyticsService.StudentOverview studentOverview(Actor actor,
            @RequestParam(name = "termId", required = false) String termId) {
        return analytics.studentOverview(actor, termId);
    }

    @GetMapping("/student/grades/export")
    public ResponseEntity<byte[]> exportStudent(Actor actor,
            @RequestParam(name = "termId", required = false) String termId) {
        return csv("my-transcript.csv", analytics.studentCsv(actor, termId));
    }

    private static ResponseEntity<byte[]> csv(String filename, byte[] content) {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
            .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
            .body(content);
    }
}
