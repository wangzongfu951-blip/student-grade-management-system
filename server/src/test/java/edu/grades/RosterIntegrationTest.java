package edu.grades;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 目录场景在真实 MySQL 上执行，每个用例用事务隔离写入的档案、成绩和审计。 */
@SpringBootTest(properties = {
    "grade.seed-enabled=true",
    "grade.session-secret=roster-integration-test-key-never-use-for-runtime"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class RosterIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        AuthIntegrationTest.mysqlProperties(registry);
    }

    @Test
    void teachersShareCreatedClassAndDuplicateOrBlankNamesAreRejected() throws Exception {
        Cookie wang = teacher();
        Cookie li = login("T1002", "123456", "TEACHER");
        var name = "软件工程 2498 班";
        JsonNode created = body(mvc.perform(post("/api/classes").cookie(wang)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name", "  " + name + "  "))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value(name))
            .andExpect(jsonPath("$.studentCount").value(0)).andReturn());
        mvc.perform(get("/api/classes").cookie(li))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].name", hasItem(name)));

        mvc.perform(post("/api/classes").cookie(wang).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("name", name))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_NAME_DUPLICATE"));
        mvc.perform(post("/api/classes").cookie(wang).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.details[0].field").value("name"));
        assertThat(jdbc.queryForObject("SELECT id FROM class_group WHERE name_active = ?", Long.class, name))
            .isEqualTo(created.path("id").asLong());
    }

    @Test
    void renamePreservesHistoryAndRejectsOccupiedName() throws Exception {
        Cookie wang = teacher();
        long classId = classId("软件工程 2401 班");
        long courseId = courseId("CS201");
        JsonNode originalRows = sheet(wang, courseId, classId).path("rows");
        String renamed = "软件工程 2401 班（卓越）";
        mvc.perform(patch("/api/classes/{classId}", classId).cookie(wang)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name", renamed))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.studentCount").value(5))
            .andExpect(jsonPath("$.name").value(renamed));
        assertThat(sheet(wang, courseId, classId).path("rows")).isEqualTo(originalRows);
        assertThat(auditValue("CLASS_RENAME", classId, "$.newName")).isEqualTo(renamed);

        mvc.perform(patch("/api/classes/{classId}", classId).cookie(wang).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("name", "软件工程 2402 班"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_NAME_DUPLICATE"));
        assertThat(jdbc.queryForObject("SELECT name FROM class_group WHERE id = ?", String.class, classId))
            .isEqualTo(renamed);
    }

    @Test
    void createsStudentAndWorkingCredentialsOnlyInCreationResponse() throws Exception {
        Cookie wang = teacher();
        long classId = classId("软件工程 2401 班");
        String studentNo = "24068240106";
        createStudent(wang, classId, studentNo, "张六")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNumber()).andExpect(jsonPath("$.classId").value(classId))
            .andExpect(jsonPath("$.account.username").value(studentNo))
            .andExpect(jsonPath("$.account.initialPassword").value("240106"));
        login(studentNo, "240106", "STUDENT");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = ?", String.class, studentNo))
            .matches("\\$2a\\$10\\$.{53}");

        mvc.perform(get("/api/students").cookie(wang).param("keyword", "张六").param("classId", Long.toString(classId)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].studentNo").value(studentNo))
            .andExpect(jsonPath("$.items[0].account").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.items[0].initialPassword").doesNotHaveJsonPath());
        mvc.perform(get("/api/classes").cookie(wang))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.id == " + classId + ")].studentCount", hasItem(6)));
    }

    @Test
    void studentValidationAndDuplicatesDoNotLeaveAnAccountOrChangeExistingGroup() throws Exception {
        Cookie wang = teacher();
        long target = classId("软件工程 2401 班");
        long current = classId("软件工程 2402 班");
        createStudent(wang, target, "24068240201", "同号")
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_NO_DUPLICATE"))
            .andExpect(jsonPath("$.details[0].classId").value(current))
            .andExpect(jsonPath("$.details[0].className").value("软件工程 2402 班"));
        createStudent(wang, target, "24068240101", "张一")
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_NO_DUPLICATE"));
        createStudent(wang, target, "24068240107", "")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.details[0].field").value("name"));
        createStudent(wang, target, "T1001", "同号")
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_NO_DUPLICATE"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username = '24068240107'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE student_no = 'T1001'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT current_class_id FROM student WHERE student_no = '24068240201'", Long.class))
            .isEqualTo(current);
    }

    @Test
    void deletingEmptyClassAllowsNameReuseWhileEstablishedClassProtectionsApply() throws Exception {
        Cookie wang = teacher();
        String name = "软件工程 2409 班";
        long empty = createClass(wang, name);
        mvc.perform(delete("/api/classes/{classId}", empty).cookie(wang)).andExpect(status().isNoContent());
        mvc.perform(get("/api/classes").cookie(wang))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].name", not(hasItem(name))));
        assertThat(auditValue("CLASS_DELETE", empty, "$.oldName")).isEqualTo(name);
        assertThat(createClass(wang, name)).isNotEqualTo(empty);

        long populated = createClass(wang, "无已确认成绩的班级");
        createStudent(wang, populated, "R240900", "陈一").andExpect(status().isCreated());
        mvc.perform(delete("/api/classes/{classId}", populated).cookie(wang))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_NOT_EMPTY"))
            .andExpect(jsonPath("$.details[0].value").value(1));
        long confirmed = classId("软件工程 2401 班");
        mvc.perform(delete("/api/classes/{classId}", confirmed).cookie(wang))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_HAS_CONFIRMED_GRADES"));
        assertThat(sheet(wang, courseId("CS203"), confirmed).path("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void movingStudentKeepsHistoricMembershipAndDraftScores() throws Exception {
        Cookie wang = teacher();
        long before = classId("软件工程 2401 班");
        long after = classId("软件工程 2402 班");
        long student = studentId("24068240101");
        long course = courseId("CS201");
        updateStudent(wang, student, Map.of("classId", after))
            .andExpect(status().isOk()).andExpect(jsonPath("$.classId").value(after))
            .andExpect(jsonPath("$.className").value("软件工程 2402 班"));

        JsonNode firstSheet = sheet(wang, course, before);
        assertThat(firstSheet.path("rows").findValuesAsText("studentNo")).contains("24068240101");
        assertThat(firstSheet.path("rows").get(0).path("score").asInt()).isEqualTo(78);
        assertThat(sheet(wang, course, after).path("rows").findValuesAsText("studentNo")).doesNotContain("24068240101");
        assertThat(auditValue("STUDENT_MOVE_CLASS", student, "$.oldClassId")).isEqualTo(Long.toString(before));
        assertThat(auditValue("STUDENT_MOVE_CLASS", student, "$.newClassId")).isEqualTo(Long.toString(after));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE current_class_id = ?", Integer.class, before)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE current_class_id = ?", Integer.class, after)).isEqualTo(4);
    }

    @Test
    void deletingFormerClassKeepsUnconfirmedHistoricalRosterAndGradesReadable() throws Exception {
        Cookie wang = teacher();
        long previous = createClass(wang, "已转出的历史班");
        long destination = classId("软件工程 2402 班");
        long student = body(createStudent(wang, previous, "R240901", "曾一").andExpect(status().isCreated()).andReturn())
            .path("id").asLong();
        long course = courseId("CS201");
        jdbc.update("INSERT INTO course_class (course_id, class_group_id) VALUES (?, ?)", course, previous);
        jdbc.update("INSERT INTO enrollment (course_id, student_id, group_class_id) VALUES (?, ?, ?)", course, student, previous);
        jdbc.update("INSERT INTO grade_sheet (course_id, class_group_id) VALUES (?, ?)", course, previous);
        jdbc.update("""
            INSERT INTO grade (sheet_id, student_id, score)
            SELECT id, ?, 71 FROM grade_sheet WHERE course_id = ? AND class_group_id = ?
            """, student, course, previous);

        updateStudent(wang, student, Map.of("classId", destination)).andExpect(status().isOk());
        mvc.perform(delete("/api/classes/{classId}", previous).cookie(wang)).andExpect(status().isNoContent());
        assertThat(sheet(wang, course, previous).path("rows").get(0).path("score").asInt()).isEqualTo(71);
        assertThat(jdbc.queryForObject("SELECT current_class_id FROM student WHERE id = ?", Long.class, student)).isEqualTo(destination);
    }

    @Test
    void updatingStudentProfileKeepsLoginAndSupportsAnExplicitNullClass() throws Exception {
        Cookie wang = teacher();
        long classId = classId("软件工程 2401 班");
        long student = body(createStudent(wang, classId, "R987", "王甲").andExpect(status().isCreated())
            .andExpect(jsonPath("$.account.initialPassword").value("00R987")).andReturn()).path("id").asLong();

        updateStudent(wang, student, Map.of("studentNo", "24068240102"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_NO_DUPLICATE"));
        assertThat(jdbc.queryForObject("SELECT student_no FROM student WHERE id = ?", String.class, student)).isEqualTo("R987");
        updateStudent(wang, student, Map.of("studentNo", "R987B", "name", "王乙"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.classId").value(classId))
            .andExpect(jsonPath("$.studentNo").value("R987B")).andExpect(jsonPath("$.name").value("王乙"));
        Cookie originalAccount = login("R987", "00R987", "STUDENT");
        mvc.perform(get("/api/auth/me").cookie(originalAccount))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("R987"))
            .andExpect(jsonPath("$.displayName").value("王乙"));
        mvc.perform(patch("/api/students/{studentId}", student).cookie(wang).contentType(MediaType.APPLICATION_JSON)
            .content("{\"classId\":null}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.classId").value(nullValue()));
        assertThat(auditValue("STUDENT_MOVE_CLASS", student, "$.oldClassId")).isEqualTo(Long.toString(classId));
    }

    @Test
    void studentSearchHonorsPaginationAndRejectsUnauthorizedRequestsBeforeParameters() throws Exception {
        Cookie wang = teacher();
        long classId = classId("软件工程 2401 班");
        mvc.perform(get("/api/students").cookie(wang).param("size", "2").param("page", "2").param("classId", Long.toString(classId)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.total").value(5)).andExpect(jsonPath("$.items[0].studentNo").value("24068240103"));
        for (String query : new String[] {"99999999999", "%"}) {
            mvc.perform(get("/api/students").cookie(wang).param("keyword", query))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
        }
        mvc.perform(get("/api/students").cookie(wang).param("size", "101"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details[0].field").value("size"));

        Cookie student = login("24068240101", "240101", "STUDENT");
        mvc.perform(get("/api/students").cookie(student)).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_ROLE"));
        mvc.perform(post("/api/classes").cookie(student).contentType(MediaType.APPLICATION_JSON).content("{"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_ROLE"));
        mvc.perform(patch("/api/classes/99999999999").cookie(wang).contentType(MediaType.APPLICATION_JSON).content("{"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private long createClass(Cookie actor, String name) throws Exception {
        return body(mvc.perform(post("/api/classes").cookie(actor).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("name", name)))).andExpect(status().isCreated()).andReturn())
            .path("id").asLong();
    }

    private ResultActions createStudent(Cookie actor, long classId, String number, String name) throws Exception {
        return mvc.perform(post("/api/classes/{classId}/students", classId).cookie(actor).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("name", name, "studentNo", number))));
    }

    private ResultActions updateStudent(Cookie actor, long studentId, Map<String, ?> fields) throws Exception {
        return mvc.perform(patch("/api/students/{studentId}", studentId).cookie(actor).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(fields)));
    }

    private JsonNode sheet(Cookie actor, long course, long classId) throws Exception {
        return body(mvc.perform(get("/api/courses/{courseId}/sheets/{classId}", course, classId).cookie(actor))
            .andExpect(status().isOk()).andReturn());
    }

    private String auditValue(String action, long target, String path) {
        return jdbc.queryForObject("""
            SELECT JSON_UNQUOTE(JSON_EXTRACT(detail, ?)) FROM audit_log
            WHERE action = ? AND target_id = ? ORDER BY id DESC LIMIT 1
            """, String.class, path, action, target);
    }

    private long classId(String name) {
        return jdbc.queryForObject("SELECT id FROM class_group WHERE name_active = ?", Long.class, name);
    }

    private long courseId(String code) {
        return jdbc.queryForObject("SELECT id FROM course WHERE code = ?", Long.class, code);
    }

    private long studentId(String number) {
        return jdbc.queryForObject("SELECT id FROM student WHERE student_no = ?", Long.class, number);
    }

    private Cookie teacher() throws Exception {
        return login("T1001", "123456", "TEACHER");
    }

    private Cookie login(String username, String password, String role) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value(role)).andReturn();
        return MockCookie.parse(result.getResponse().getHeader(HttpHeaders.SET_COOKIE));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }
}
