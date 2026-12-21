package edu.grades;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "grade.seed-enabled=true",
    "grade.session-secret=grade-integration-test-key-never-use-for-runtime"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class AnalyticsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        AuthIntegrationTest.mysqlProperties(registry);
    }

    @Test
    void teacherOverviewUsesRealGradesAndSeparatesMissingFromFailed() throws Exception {
        mvc.perform(get("/api/teacher/overview").cookie(login("T1001", "123456")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.courseCount").value(11))
            .andExpect(jsonPath("$.total").value(52)).andExpect(jsonPath("$.entered").value(46))
            .andExpect(jsonPath("$.unentered").value(6)).andExpect(jsonPath("$.failed").value(12))
            .andExpect(jsonPath("$.distribution.length()").value(5))
            .andExpect(jsonPath("$.courses.length()").value(11));
    }

    @Test
    void courseAnalyticsIsScopedToItsOwner() throws Exception {
        long courseId = jdbc.queryForObject("SELECT id FROM course WHERE code = 'CS201'", Long.class);
        mvc.perform(get("/api/courses/" + courseId + "/analytics").cookie(login("T1001", "123456")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("CS201"))
            .andExpect(jsonPath("$.total").value(6)).andExpect(jsonPath("$.unentered").value(2))
            .andExpect(jsonPath("$.students.length()").value(6));
        mvc.perform(get("/api/courses/" + courseId + "/analytics").cookie(login("T1002", "123456")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_COURSE"));
    }

    @Test
    void teacherExportContainsSavedGradesAndRejectsStudentRole() throws Exception {
        long courseId = jdbc.queryForObject("SELECT id FROM course WHERE code = 'CS201'", Long.class);
        Cookie teacher = login("T1001", "123456");
        var result = mvc.perform(get("/api/courses/" + courseId + "/grades/export").cookie(teacher))
            .andExpect(status().isOk()).andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
            .andReturn();
        String csv = text(result.getResponse().getContentAsByteArray());
        assertThat(csv).contains("课程代码,课程名称,班级,学号,姓名,成绩,成绩册状态", "CS201", "张一");
        mvc.perform(get("/api/courses/" + courseId + "/grades/export").cookie(login("24068240101", "240101")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_ROLE"));
    }

    @Test
    void studentExportContainsOnlyOwnPublishedGrades() throws Exception {
        var result = mvc.perform(get("/api/student/grades/export").cookie(login("24068240101", "240101")))
            .andExpect(status().isOk()).andReturn();
        String csv = text(result.getResponse().getContentAsByteArray());
        assertThat(csv).contains("编译原理", "88", "王老师").doesNotContain("数据结构");
    }

    @Test
    void transcriptHonorsSelectedTermAndExcludesDrafts() throws Exception {
        Cookie student = login("24068240101", "240101");
        long termId = jdbc.queryForObject("SELECT term_id FROM course WHERE code = 'CS203'", Long.class);
        var response = mvc.perform(get("/api/student/grades/export").cookie(student)
                .param("termId", Long.toString(termId)))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(text(response.getContentAsByteArray())).contains("编译原理")
            .doesNotContain("Java 程序设计", "数据结构");
        mvc.perform(get("/api/student/grades/export").cookie(student).param("termId", "bad"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/student/grades/export").cookie(login("T1001", "123456")))
            .andExpect(status().isForbidden());
    }

    @Test
    void auditLogsCannotBeReadByStudents() throws Exception {
        mvc.perform(get("/api/teacher/audit-logs").cookie(login("T1001", "123456")))
            .andExpect(status().isOk());
        mvc.perform(get("/api/teacher/audit-logs").cookie(login("24068240101", "240101")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_ROLE"));
    }

    @Test
    void studentOverviewMatchesPublishedCourseCreditsAndGradePoints() throws Exception {
        Cookie student = login("24068240101", "240101");
        var courseResult = mvc.perform(get("/api/student/courses").cookie(student))
            .andExpect(status().isOk()).andReturn();
        var courses = json.readTree(courseResult.getResponse().getContentAsByteArray());
        double weighted = 0, points = 0, credits = 0, earned = 0;
        for (var course : courses) {
            if (!course.path("published").asBoolean() || course.path("score").isNull()) continue;
            double courseCredits = course.path("credits").asDouble();
            int score = course.path("score").asInt();
            weighted += score * courseCredits;
            points += course.path("gradePoint").asDouble() * courseCredits;
            credits += courseCredits;
            if (score >= 60) earned += courseCredits;
        }
        var result = mvc.perform(get("/api/student/overview").cookie(student))
            .andExpect(status().isOk()).andReturn();
        var overview = json.readTree(result.getResponse().getContentAsByteArray());
        assertThat(overview.path("average").asDouble()).isCloseTo(weighted / credits, org.assertj.core.data.Offset.offset(0.051));
        assertThat(overview.path("gpa").asDouble()).isCloseTo(points / credits, org.assertj.core.data.Offset.offset(0.006));
        assertThat(overview.path("earnedCredits").asDouble()).isEqualTo(earned);
        for (var course : courses) {
            if (course.path("published").asBoolean() && !course.path("score").isNull() && course.path("score").asInt() < 60) {
                assertThat(course.path("creditEarned").asBoolean()).isFalse();
                assertThat(course.path("gradePoint").asDouble()).isZero();
                assertThat(course.path("makeupAt").asText()).isNotBlank();
            }
        }
    }

    @Test
    void courseQueriesCanBeArchivedByTerm() throws Exception {
        Cookie teacher = login("T1001", "123456");
        var result = mvc.perform(get("/api/courses").cookie(teacher)).andExpect(status().isOk()).andReturn();
        var cs201 = json.readTree(result.getResponse().getContentAsByteArray()).findValues("code");
        jdbc.update("UPDATE course SET term_id = (SELECT id FROM academic_term WHERE code = '2026-2027-1') WHERE code = 'CS203'");
        long termId = jdbc.queryForObject("SELECT term_id FROM course WHERE code = 'CS201'", Long.class);
        mvc.perform(get("/api/courses").param("termId", Long.toString(termId)).cookie(teacher))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].code", org.hamcrest.Matchers.hasItem("CS201")))
            .andExpect(jsonPath("$[*].code", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CS203"))));
        mvc.perform(get("/api/terms").cookie(login("24068240101", "240101")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].makeupAt").isNotEmpty());
    }

    @Test
    void confirmingFailedGradeCreatesStudentAndTeacherMakeupNotifications() throws Exception {
        long courseId = jdbc.queryForObject("SELECT id FROM course WHERE code = 'CS201'", Long.class);
        long classId = jdbc.queryForObject("SELECT id FROM class_group WHERE name = '软件工程 2401 班'", Long.class);
        jdbc.update("""
            UPDATE grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
            SET g.score = 80 WHERE sh.course_id = ? AND sh.class_group_id = ? AND g.score IS NULL
            """, courseId, classId);
        jdbc.update("""
            INSERT INTO grade (sheet_id, student_id, score, updated_by)
            SELECT sh.id, e.student_id, 80, sh.confirmed_by FROM grade_sheet sh
            JOIN enrollment e ON e.course_id = sh.course_id AND e.group_class_id = sh.class_group_id AND e.status = 'ACTIVE'
            LEFT JOIN grade g ON g.sheet_id = sh.id AND g.student_id = e.student_id
            WHERE sh.course_id = ? AND sh.class_group_id = ? AND g.id IS NULL
            """, courseId, classId);
        Cookie teacher = login("T1001", "123456");
        mvc.perform(post("/api/courses/{courseId}/sheets/{classId}/confirm", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":0}"))
            .andExpect(status().isOk());
        var studentResult = mvc.perform(get("/api/notifications").cookie(login("24068240102", "240102")))
            .andExpect(status().isOk()).andReturn();
        String studentNotices = text(studentResult.getResponse().getContentAsByteArray());
        assertThat(studentNotices).contains("课程成绩未及格", "数据结构", "55", "补考时间");
        var teacherResult = mvc.perform(get("/api/notifications").cookie(teacher))
            .andExpect(status().isOk()).andReturn();
        assertThat(text(teacherResult.getResponse().getContentAsByteArray())).contains("学生成绩预警", "张二", "补考时间");
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8).replaceFirst("^\uFEFF", "");
    }

    private Cookie login(String username, String password) throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return MockCookie.parse(result.getResponse().getHeader("Set-Cookie"));
    }
}
