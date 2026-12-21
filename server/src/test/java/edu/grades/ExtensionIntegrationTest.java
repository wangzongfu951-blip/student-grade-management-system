package edu.grades;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 分项成绩折算、0 分原因与成绩异议工单的端到端验证，每个场景回滚。 */
@SpringBootTest(properties = {
    "grade.seed-enabled=true",
    "grade.session-secret=extension-test-key-never-use-for-runtime"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class ExtensionIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        TestMySql.configure(registry);
    }

    @Test
    void componentsAreWeightedAndZeroScoreRequiresReason() throws Exception {
        Cookie teacher = login("T1001", "123456");
        long courseId = courseId(teacher, "CS201");
        long classId = classId(teacher, courseId, "2401");
        JsonNode sheet = read(get("/api/courses/" + courseId + "/sheets/" + classId).cookie(teacher));
        int version = sheet.path("version").asInt();
        long studentId = sheet.path("rows").get(0).path("studentId").asLong();

        // 平时 80、考勤 90、期末 70、其他 100 → 0.3*80 + 0.1*90 + 0.5*70 + 0.1*100 = 78
        ArrayNode components = json.createArrayNode();
        for (JsonNode row : sheet.path("rows")) {
            components.addObject().put("studentId", row.path("studentId").asLong())
                .put("regularScore", 80).put("attendanceScore", 90).put("finalScore", 70).put("otherScore", 100);
        }
        mvc.perform(put("/api/courses/{courseId}/sheets/{classId}", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("expectedVersion", version, "items", components))))
            .andExpect(status().isOk());
        JsonNode afterComponents = read(get("/api/courses/" + courseId + "/sheets/" + classId).cookie(teacher));
        assertThat(rowOf(afterComponents, studentId).path("score").asInt()).isEqualTo(78);
        assertThat(rowOf(afterComponents, studentId).path("regularScore").asInt()).isEqualTo(80);

        // 0 分未选原因可以暂存，但最终确认必须补全原因。
        ArrayNode zeros = json.createArrayNode();
        for (JsonNode row : afterComponents.path("rows")) {
            zeros.addObject().put("studentId", row.path("studentId").asLong()).put("score", 0);
        }
        mvc.perform(put("/api/courses/{courseId}/sheets/{classId}", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("expectedVersion", version + 1, "items", zeros))))
            .andExpect(status().isOk());
        mvc.perform(post("/api/courses/{courseId}/sheets/{classId}/confirm", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":%d}".formatted(version + 2)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SHEET_ZERO_REASON_MISSING"));

        ArrayNode reasons = json.createArrayNode();
        for (JsonNode row : afterComponents.path("rows")) {
            reasons.addObject().put("studentId", row.path("studentId").asLong()).put("score", 0)
                .put("zeroReason", "ABSENT");
        }
        mvc.perform(put("/api/courses/{courseId}/sheets/{classId}", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("expectedVersion", version + 2, "items", reasons))))
            .andExpect(status().isOk());
        mvc.perform(post("/api/courses/{courseId}/sheets/{classId}/confirm", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":%d}".formatted(version + 3)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"));
        JsonNode confirmed = read(get("/api/courses/" + courseId + "/sheets/" + classId).cookie(teacher));
        assertThat(rowOf(confirmed, studentId).path("zeroReason").asText()).isEqualTo("ABSENT");
        assertThat(rowOf(confirmed, studentId).path("score").asInt()).isZero();
    }

    @Test
    void studentAppealIsVisibleToTeacherAndResultReturnsToStudent() throws Exception {
        Cookie teacher = login("T1001", "123456");
        long courseId = courseId(teacher, "CS201");
        long classId = classId(teacher, courseId, "2401");
        publishAll(teacher, courseId, classId);

        Cookie student = login("24068240101", "240101");
        mvc.perform(post("/api/student/appeals").cookie(student).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"courseId":%d,"reason":"平时分统计有误，请老师核对后反馈"}
                    """.formatted(courseId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.studentNo").value("24068240101"));

        // 同一课程未结案时不能重复提交。
        mvc.perform(post("/api/student/appeals").cookie(student).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"courseId":%d,"reason":"再次提交同样的异议说明"}
                    """.formatted(courseId)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("APPEAL_DUPLICATE"));

        JsonNode teacherList = read(get("/api/teacher/appeals").param("status", "PENDING").cookie(teacher));
        assertThat(teacherList.isArray()).isTrue();
        long appealId = teacherList.get(0).path("id").asLong();

        mvc.perform(patch("/api/appeals/{id}", appealId).cookie(teacher).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"RESOLVED\",\"reply\":\"已核对平时分，如需更正请提交学院复核\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESOLVED"));

        JsonNode mine = read(get("/api/student/appeals").cookie(student));
        assertThat(mine.get(0).path("status").asText()).isEqualTo("RESOLVED");
        assertThat(mine.get(0).path("reply").asText()).contains("学院复核");
        assertThat(mine.get(0).path("revision").asInt()).isEqualTo(1);
        mvc.perform(get("/api/student/courses/{id}/grade", courseId).cookie(student))
            .andExpect(status().isOk()).andExpect(jsonPath("$.score").value(75));
        mvc.perform(get("/api/notifications").cookie(student))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].category").value("GRADE_APPEAL"));
    }

    @Test
    void appealNotifiesOwnerAndRejectsStaleRepliesWithoutChangingConfirmedGrade() throws Exception {
        Cookie teacher = login("T1001", "123456");
        Cookie student = login("24068240101", "240101");
        long courseId = courseId(teacher, "CS203");
        JsonNode ticket = read(post("/api/student/appeals").cookie(student)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("courseId", courseId, "reason", "请核对卷面分与平时分"))));
        long id = ticket.path("id").asLong();
        assertThat(ticket.path("revision").asInt(-1)).isZero();
        mvc.perform(get("/api/notifications").cookie(teacher))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].category").value("GRADE_APPEAL"))
            .andExpect(jsonPath("$[0].courseId").value((int) courseId));
        String processing = json.writeValueAsString(Map.of("status", "PROCESSING", "expectedRevision", 0));
        JsonNode first = read(patch("/api/appeals/{id}", id).cookie(teacher)
            .contentType(MediaType.APPLICATION_JSON).content(processing));
        assertThat(first.path("revision").asInt()).isEqualTo(1);
        mvc.perform(patch("/api/appeals/{id}", id).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content(processing))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("APPEAL_VERSION_CONFLICT"));
        String resolved = json.writeValueAsString(Map.of("status", "RESOLVED", "expectedRevision", 1,
            "reply", "已核查成绩构成，详见原成绩单"));
        mvc.perform(patch("/api/appeals/{id}", id).cookie(login("T1002", "123456"))
                .contentType(MediaType.APPLICATION_JSON).content(resolved))
            .andExpect(status().isForbidden());
        mvc.perform(patch("/api/appeals/{id}", id).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content(resolved))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(patch("/api/appeals/{id}", id).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content(resolved))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("APPEAL_CLOSED"));
        mvc.perform(get("/api/teacher/audit-logs").cookie(teacher))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("APPEAL_HANDLE"));
        mvc.perform(get("/api/student/courses/{id}/grade", courseId).cookie(student))
            .andExpect(status().isOk()).andExpect(jsonPath("$.score").value(88));
    }

    private void publishAll(Cookie teacher, long courseId, long classId) throws Exception {
        JsonNode sheet = read(get("/api/courses/" + courseId + "/sheets/" + classId).cookie(teacher));
        int version = sheet.path("version").asInt();
        ArrayNode items = json.createArrayNode();
        for (JsonNode row : sheet.path("rows")) {
            items.addObject().put("studentId", row.path("studentId").asLong()).put("score", 75);
        }
        mvc.perform(put("/api/courses/{courseId}/sheets/{classId}", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("expectedVersion", version, "items", items))))
            .andExpect(status().isOk());
        mvc.perform(post("/api/courses/{courseId}/sheets/{classId}/confirm", courseId, classId).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":%d}".formatted(version + 1)))
            .andExpect(status().isOk());
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return result.getResponse().getCookies()[0];
    }

    private long courseId(Cookie cookie, String code) throws Exception {
        for (JsonNode course : read(get("/api/courses").cookie(cookie))) {
            if (code.equals(course.path("code").asText())) return course.path("id").asLong();
        }
        throw new IllegalStateException("seed 中缺少课程 " + code);
    }

    private long classId(Cookie cookie, long courseId, String keyword) throws Exception {
        for (JsonNode group : read(get("/api/courses/" + courseId).cookie(cookie)).path("classes")) {
            if (group.path("className").asText().contains(keyword)) return group.path("classId").asLong();
        }
        throw new IllegalStateException("课程缺少包含 " + keyword + " 的班级");
    }

    private JsonNode rowOf(JsonNode sheet, long studentId) {
        for (JsonNode row : sheet.path("rows")) {
            if (row.path("studentId").asLong() == studentId) return row;
        }
        throw new IllegalStateException("成绩册缺少学生 " + studentId);
    }

    private JsonNode read(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
