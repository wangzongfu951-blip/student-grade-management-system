package edu.grades;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 用真实 MySQL 验证课程写入、成员状态约束和统计。每个用例结束回滚测试数据。 */
@SpringBootTest(properties = {
        "grade.seed-enabled=true",
        "grade.session-secret=grade-integration-test-key-never-use-for-runtime"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class CourseIntegrationTest {
    private static final String COURSES = "/api/courses";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry properties) {
        AuthIntegrationTest.mysqlProperties(properties);
    }

    @Test
    void createsCoursesOwnedBySessionTeacherAndOnlyEnforcesCodesWithinTeacher() throws Exception {
        Cookie wang = teacher("T1001");
        Cookie li = teacher("T1002");
        mvc.perform(request(post(COURSES), wang, Map.of("code", "CS901", "name", "计算机网络", "teacherId", 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.studentCount").value(0));
        assertThat(courseId(wang, "CS901")).isPositive();
        assertThat(courseId(li, "CS901")).isZero();
        mvc.perform(request(post(COURSES), li, Map.of("code", "CS901", "name", "计算机网络")))
                .andExpect(status().isCreated());
        mvc.perform(request(post(COURSES), wang, Map.of("code", "cs901", "name", "计算机网络")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("code"));
        mvc.perform(request(post(COURSES), wang, Map.of("code", "CS901", "name", "重复代码")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_CODE_DUPLICATE"));
    }

    @Test
    void editsOnlyOwnerMetadataAndDoesNotTouchMembersOrGrades() throws Exception {
        Cookie wang = teacher("T1001");
        long own = courseId(wang, "CS201");
        long foreign = courseId(teacher("T1002"), "CS202");
        JsonNode before = members(wang, own);
        mvc.perform(request(patch(COURSES + "/{id}", own), wang, Map.of("name", "数据结构与算法")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("数据结构与算法"))
                .andExpect(jsonPath("$.code").value("CS201"))
                .andExpect(jsonPath("$.studentCount").value(6));
        assertThat(members(wang, own)).isEqualTo(before);
        mvc.perform(patch(COURSES + "/{id}", foreign).cookie(wang).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_COURSE"))
                .andExpect(jsonPath("$.details").isEmpty());
        mvc.perform(request(patch(COURSES + "/{id}", courseId(wang, "CS203")), wang, Map.of("code", "CS201")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_CODE_DUPLICATE"));
    }

    @Test
    void batchesActualAdditionsAndKeepsAnExistingDraftZeroAcrossRetries() throws Exception {
        Cookie wang = teacher("T1001");
        long course = courseId(wang, "CS201");
        long class2 = classId(wang, "2402");
        mvc.perform(batch(wang, course, class2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.skippedStudents[0].studentNo").value("24068240201"))
                .andExpect(jsonPath("$.skippedStudents[0].reason").value("ALREADY_ENROLLED"));
        mvc.perform(batch(wang, course, class2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.skipped").value(3));
        JsonNode roster = rows(get(COURSES + "/{id}/students", course).param("classId", Long.toString(class2)).cookie(wang));
        assertThat(roster.size()).isEqualTo(3);
        assertThat(find(roster, "studentNo", "24068240201").path("score").intValue()).isZero();
        assertThat(find(roster, "studentNo", "24068240202").path("score").isNull()).isTrue();
    }

    @Test
    void addsOneStudentInTheirClassSnapshotAndRejectsMissingUnassignedOrDuplicateStudents() throws Exception {
        Cookie wang = teacher("T1001");
        long course = courseId(wang, "CS201");
        long class1 = classId(wang, "2401");
        long class2 = classId(wang, "2402");
        MvcResult addition = mvc.perform(add(wang, course, "24068240202"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.groupClassId").value(class2))
                .andExpect(jsonPath("$.score").value(nullValue()))
                .andReturn();
        long studentId = body(addition).path("studentId").longValue();
        mvc.perform(request(patch("/api/students/{id}", studentId), wang, Map.of("classId", class1)))
                .andExpect(status().isOk());
        assertThat(find(members(wang, course), "studentNo", "24068240202").path("groupClassId").longValue())
                .isEqualTo(class2);
        long newStudentId = body(mvc.perform(request(post("/api/classes/{id}/students", class2), wang,
                Map.of("studentNo", "24068249998", "name", "待分班学生"))).andExpect(status().isCreated()).andReturn())
                .path("id").longValue();
        mvc.perform(request(patch("/api/students/{id}", newStudentId), wang, json.createObjectNode().putNull("classId")))
                .andExpect(status().isOk());
        mvc.perform(add(wang, course, "24068249998")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STUDENT_WITHOUT_CLASS"));
        mvc.perform(add(wang, course, "24068240202")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ENROLLMENT_DUPLICATE"));
        mvc.perform(add(wang, course, "99999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void savedZeroRequiresClearingBeforeRemovalAndRejoiningStartsUnentered() throws Exception {
        Cookie wang = teacher("T1001");
        long course = courseId(wang, "CS201");
        long class2 = classId(wang, "2402");
        long studentId = find(members(wang, course), "studentNo", "24068240201").path("studentId").longValue();
        mvc.perform(delete(COURSES + "/{id}/students/{studentId}", course, studentId).cookie(wang))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.details[0].field").value("score"));
        assertThat(find(members(wang, course), "studentNo", "24068240201").path("score").intValue()).isZero();

        String sheet = COURSES + "/" + course + "/sheets/" + class2;
        int version = rows(get(sheet).cookie(wang)).path("version").intValue();
        var clear = json.createObjectNode().put("studentId", studentId).putNull("score");
        mvc.perform(request(put(sheet), wang, Map.of("expectedVersion", version, "items", List.of(clear))))
                .andExpect(status().isOk());
        mvc.perform(delete(COURSES + "/{id}/students/{studentId}", course, studentId).cookie(wang))
                .andExpect(status().isNoContent());
        assertThat(find(members(wang, course), "studentNo", "24068240201").isMissingNode()).isTrue();
        mvc.perform(add(wang, course, "24068240201"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.score").value(nullValue()));
    }

    @Test
    void confirmedGroupsPermitNoNewMembershipAndStillReportDuplicateOnlyBatches() throws Exception {
        Cookie wang = teacher("T1001");
        long course = courseId(wang, "CS203");
        long class1 = classId(wang, "2401");
        mvc.perform(batch(wang, course, class1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0)).andExpect(jsonPath("$.skipped").value(5));
        long existing = members(wang, course).get(0).path("studentId").longValue();
        mvc.perform(request(post("/api/classes/{id}/students", class1), wang,
                Map.of("studentNo", "24068249997", "name", "待入课学生"))).andExpect(status().isCreated());
        mvc.perform(add(wang, course, "24068249997"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_CONFIRMED"));
        mvc.perform(batch(wang, course, class1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_CONFIRMED"));
        mvc.perform(delete(COURSES + "/{id}/students/{studentId}", course, existing).cookie(wang))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_CONFIRMED"));
        assertThat(members(wang, course).size()).isEqualTo(5);
    }

    @Test
    void statisticsDistinguishNullZeroAndThePassingThreshold() throws Exception {
        Cookie wang = teacher("T1001");
        long course = body(mvc.perform(request(post(COURSES), wang,
                Map.of("code", "CS902", "name", "统计测试")))
                .andExpect(status().isCreated()).andReturn()).path("id").longValue();
        long class2 = classId(wang, "2402");
        mvc.perform(batch(wang, course, class2)).andExpect(status().isOk());
        mvc.perform(add(wang, course, "24068240101")).andExpect(status().isCreated());
        String sheet = COURSES + "/" + course + "/sheets/" + class2;
        JsonNode opened = rows(get(sheet).cookie(wang));
        List<Integer> scores = List.of(0, 59, 60);
        var edits = json.createArrayNode();
        for (int index = 0; index < scores.size(); index++) {
            edits.addObject().put("studentId", opened.path("rows").get(index).path("studentId").longValue())
                    .put("score", scores.get(index));
        }
        mvc.perform(request(put(sheet), wang, Map.of("expectedVersion", opened.path("version").intValue(), "items", edits)))
                .andExpect(status().isOk());
        mvc.perform(get(COURSES + "/{id}/stats", course).cookie(wang))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStudents").value(4))
                .andExpect(jsonPath("$.unentered").value(1))
                .andExpect(jsonPath("$.failed").value(2))
                .andExpect(jsonPath("$.classes[0].failed").value(0))
                .andExpect(jsonPath("$.classes[1].entered").value(3));
        mvc.perform(get(COURSES + "/{id}/stats", course).cookie(teacher("T1002")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.totalStudents").doesNotExist());
    }

    private Cookie teacher(String username) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "123456"))))
                .andExpect(status().isOk()).andReturn();
        return MockCookie.parse(result.getResponse().getHeader(HttpHeaders.SET_COOKIE));
    }

    private long courseId(Cookie cookie, String code) throws Exception {
        return find(rows(get(COURSES).cookie(cookie)), "code", code).path("id").longValue();
    }

    private long classId(Cookie cookie, String suffix) throws Exception {
        for (JsonNode group : rows(get("/api/classes").cookie(cookie))) {
            if (group.path("name").asText().contains(suffix)) return group.path("id").longValue();
        }
        throw new AssertionError("测试库缺少班级 " + suffix);
    }

    private JsonNode members(Cookie cookie, long course) throws Exception {
        return rows(get(COURSES + "/{id}/students", course).cookie(cookie));
    }

    private MockHttpServletRequestBuilder batch(Cookie cookie, long course, long classId) throws Exception {
        return request(post(COURSES + "/{id}/students/batch-by-class", course), cookie, Map.of("classId", classId));
    }

    private MockHttpServletRequestBuilder add(Cookie cookie, long course, String studentNo) throws Exception {
        return request(post(COURSES + "/{id}/students", course), cookie, Map.of("studentNo", studentNo));
    }

    private MockHttpServletRequestBuilder request(MockHttpServletRequestBuilder builder, Cookie cookie, Object value)
            throws Exception {
        return builder.cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(value));
    }

    private JsonNode rows(MockHttpServletRequestBuilder builder) throws Exception {
        return body(mvc.perform(builder).andExpect(status().isOk()).andReturn());
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private static JsonNode find(JsonNode values, String key, String expected) {
        for (JsonNode value : values) {
            if (expected.equals(value.path(key).asText())) return value;
        }
        return com.fasterxml.jackson.databind.node.MissingNode.getInstance();
    }
}
