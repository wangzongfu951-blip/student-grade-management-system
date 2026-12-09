package edu.grades;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 在 MySQL 内验证暂存、冲突和公布，每个场景回滚自己的改动。 */
@SpringBootTest(properties = {
    "grade.seed-enabled=true",
    "grade.session-secret=grade-integration-test-key-never-use-for-runtime"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class GradeIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private Cookie teacher;
    private long courseId;
    private long otherClassId;
    private String sheetPath;
    private int version;
    private long first;
    private long second;
    private long fourth;
    private long fifth;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        AuthIntegrationTest.mysqlProperties(registry);
    }

    @BeforeEach
    void seedSheet() throws Exception {
        teacher = login("T1001", "123456");
        courseId = jdbc.queryForObject("SELECT id FROM course WHERE code = 'CS201'", Long.class);
        long classId = jdbc.queryForObject("SELECT id FROM class_group WHERE name_active LIKE '%2401%'", Long.class);
        otherClassId = jdbc.queryForObject("SELECT id FROM class_group WHERE name_active LIKE '%2402%'", Long.class);
        sheetPath = "/api/courses/" + courseId + "/sheets/" + classId;
        JsonNode sheet = getSheet();
        version = sheet.path("version").asInt();
        JsonNode rows = sheet.path("rows");
        first = rows.get(0).path("studentId").asLong();
        second = rows.get(1).path("studentId").asLong();
        fourth = rows.get(3).path("studentId").asLong();
        fifth = rows.get(4).path("studentId").asLong();
    }

    @Test
    void rejectsWholeDraftWhenOneScoreIsInvalid() throws Exception {
        var request = Map.of("expectedVersion", version, "items",
            List.of(Map.of("studentId", first, "score", 89), Map.of("studentId", second, "score", 88.5)));
        mvc.perform(put(sheetPath).cookie(teacher).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(request)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_OUT_OF_RANGE"))
            .andExpect(jsonPath("$.details[0].studentNo").value("24068240102"))
            .andExpect(jsonPath("$.details[0].value").value(88.5));
        JsonNode result = getSheet();
        assertThat(result.path("version").asInt()).isEqualTo(version);
        assertThat(result.path("rows").get(0).path("score").asInt()).isEqualTo(78);
    }

    @Test
    void saveSupportsPartialClearAndZeroWithoutPublishing() throws Exception {
        mvc.perform(put(sheetPath).cookie(teacher).contentType(MediaType.APPLICATION_JSON).content("""
            {"expectedVersion":%d,"items":[{"studentId":%d,"score":null},{"studentId":%d,"score":0}]}
            """.formatted(version, first, fourth)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(1)).andExpect(jsonPath("$.empty").value(1))
            .andExpect(jsonPath("$.total").value(5)).andExpect(jsonPath("$.version").value(version + 1));
        JsonNode rows = getSheet().path("rows");
        assertThat(rows.get(0).hasNonNull("score")).isFalse();
        assertThat(rows.get(1).path("score").asInt()).isEqualTo(55);
        assertThat(rows.get(3).path("score").asInt()).isZero();
        mvc.perform(get("/api/student/courses/" + courseId + "/grade").cookie(login("24068240104", "240104")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false))
            .andExpect(jsonPath("$.score").value(nullValue()));
    }

    @Test
    void staleSaveReportsCurrentVersionAndPreservesFirstWrite() throws Exception {
        saveOne(version, first, 81).andExpect(status().isOk());
        saveOne(version, first, 91).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SHEET_VERSION_CONFLICT"))
            .andExpect(jsonPath("$.details[0].currentVersion").value(version + 1))
            .andExpect(jsonPath("$.details[0].changedStudents", contains("24068240101")));
        assertThat(getSheet().path("rows").get(0).path("score").asInt()).isEqualTo(81);
        saveOne(version + 1, first, 91).andExpect(status().isOk());
        assertThat(getSheet().path("rows").get(0).path("score").asInt()).isEqualTo(91);
    }

    @Test
    void confirmationListsMissingRowsAndPublishesExactlyOnce() throws Exception {
        confirm(version).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_INCOMPLETE"))
            .andExpect(jsonPath("$.details[*].studentNo", contains("24068240104", "24068240105")));
        mvc.perform(put(sheetPath).cookie(teacher).contentType(MediaType.APPLICATION_JSON).content("""
            {"expectedVersion":%d,"items":[{"studentId":%d,"score":0,"zeroReason":"ABSENT"},{"studentId":%d,"score":61}]}
            """.formatted(version, fourth, fifth))).andExpect(status().isOk());
        confirm(version + 1).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
            .andExpect(jsonPath("$.confirmedAt").isNotEmpty());

        mvc.perform(get("/api/student/courses/" + courseId + "/grade").cookie(login("24068240104", "240104")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true)).andExpect(jsonPath("$.score").value(0));
        saveOne(version + 2, fourth, 100).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SHEET_CONFIRMED"));
        confirm(version + 2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_CONFIRMED"));
        assertThat(getSheet().path("rows").get(3).path("score").asInt()).isZero();
        mvc.perform(get("/api/courses/" + courseId + "/sheets/" + otherClassId).cookie(teacher))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void emptySheetCanBeOpenedButCannotBeConfirmed() throws Exception {
        MvcResult created = mvc.perform(post("/api/courses").cookie(teacher).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"GT-EMPTY\",\"name\":\"空成绩册验证\"}"))
            .andExpect(status().isCreated()).andReturn();
        long emptyCourse = json.readTree(created.getResponse().getContentAsByteArray()).path("id").asLong();
        String path = "/api/courses/" + emptyCourse + "/sheets/" + otherClassId;
        mvc.perform(get(path).cookie(teacher)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.rows").isEmpty());
        mvc.perform(post(path + "/confirm").cookie(teacher).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":0}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_EMPTY"));
    }

    private JsonNode getSheet() throws Exception {
        MvcResult result = mvc.perform(get(sheetPath).cookie(teacher)).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private ResultActions saveOne(int expectedVersion, long id, int score) throws Exception {
        return mvc.perform(put(sheetPath).cookie(teacher).contentType(MediaType.APPLICATION_JSON).content("""
            {"expectedVersion":%d,"items":[{"studentId":%d,"score":%d}]}
            """.formatted(expectedVersion, id, score)));
    }

    private ResultActions confirm(int expectedVersion) throws Exception {
        return mvc.perform(post(sheetPath + "/confirm").cookie(teacher).contentType(MediaType.APPLICATION_JSON)
            .content("{\"expectedVersion\":" + expectedVersion + "}"));
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return MockCookie.parse(result.getResponse().getHeader("Set-Cookie"));
    }
}
