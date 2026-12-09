package edu.grades.acceptance.shared;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** 记录当前验收场景的 HTTP 交互，真实数据库改动在场景后回滚。 */
public class AcceptanceCase {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private CucumberSpringSupport.AcceptanceClock clock;
    private MvcResult last;
    private Cookie defaultTeacher;
    private TransactionStatus transaction;

    void begin() {
        clock.time = Instant.parse("2026-01-01T00:00:00Z");
        transaction = transactions.getTransaction(new DefaultTransactionDefinition());
    }

    void rollBack() {
        if (transaction != null && !transaction.isCompleted()) {
            transactions.rollback(transaction);
        }
    }

    public JsonNode call(String method, String path, Cookie actor, Object body) {
        try {
            var http = request(HttpMethod.valueOf(method), URI.create(path));
            if (actor != null) http.cookie(actor);
            if (body != null) {
                http.contentType(MediaType.APPLICATION_JSON);
                if (body instanceof String rawJson) http.content(rawJson);
                else http.content(json.writeValueAsBytes(body));
            }
            last = mvc.perform(http).andReturn();
            return result();
        } catch (Exception failure) {
            throw new AssertionError("请求失败 " + method + " " + path, failure);
        }
    }

    public Cookie login(String username, String password) {
        call("POST", "/api/auth/login", null, Map.of("username", username, "password", password));
        String header = last.getResponse().getHeader("Set-Cookie");
        return header == null ? null : MockCookie.parse(header);
    }

    public Cookie teacher() {
        if (defaultTeacher == null) {
            MvcResult previous = last;
            defaultTeacher = login("T1001", "123456");
            assertThat(status()).isEqualTo(200);
            last = previous;
        }
        return defaultTeacher;
    }

    public void expire() {
        clock.time = clock.time.plus(Duration.ofHours(9));
    }

    public JsonNode result() {
        try {
            byte[] bytes = last.getResponse().getContentAsByteArray();
            return bytes.length == 0 ? json.nullNode() : json.readTree(bytes);
        } catch (Exception failure) {
            throw new AssertionError("解析验收响应失败", failure);
        }
    }

    public int status() {
        return last.getResponse().getStatus();
    }

    public String header(String name) {
        return last.getResponse().getHeader(name);
    }

    public JdbcTemplate jdbc() {
        return jdbc;
    }

    public long courseId(String code) {
        return jdbc.queryForObject("SELECT id FROM course WHERE code = ? ORDER BY id LIMIT 1", Long.class, code);
    }

    public long classId(String name) {
        return jdbc.queryForObject("SELECT id FROM class_group WHERE name_active = ?", Long.class, name);
    }

    public long studentId(String studentNo) {
        return jdbc.queryForObject("SELECT id FROM student WHERE student_no = ?", Long.class, studentNo);
    }

    public String sheetPath(long courseId, long classId) {
        return "/api/courses/" + courseId + "/sheets/" + classId;
    }

    public void clearPublishedForClass(long classId) {
        jdbc.update("UPDATE grade_sheet SET status = 'DRAFT', confirmed_at = NULL, confirmed_by = NULL WHERE class_group_id = ?",
            classId);
    }
}
