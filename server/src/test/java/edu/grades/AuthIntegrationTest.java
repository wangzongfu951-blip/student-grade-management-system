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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 用真实 MySQL 和完整 MVC 调用验证第一轮的身份及可见范围。 */
@SpringBootTest(properties = {
        "grade.seed-enabled=true",
        "grade.session-secret=grade-integration-test-key-never-use-for-runtime",
        "grade.session-ttl=PT8H"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AuthIntegrationTest {
    private static final String COOKIE = "GSMSESSION";
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private MutableClock sessionClock;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry properties) {
        TestMySql.configure(properties);
    }

    @BeforeEach
    void resetClock() {
        sessionClock.set(START);
    }

    @Test
    void issuesSessionCookieAndReturnsOnlyTeachersCourses() throws Exception {
        Cookie teacher = login("T1001", "123456", "TEACHER");
        mvc.perform(get("/api/auth/me").cookie(teacher).param("userId", "2").param("role", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.username").value("T1001"))
                .andExpect(jsonPath("$.displayName").value("王老师"))
                .andExpect(jsonPath("$.role").value("TEACHER"));
        mvc.perform(get("/api/courses").cookie(teacher).param("teacherId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", org.hamcrest.Matchers.hasItems("CS201", "CS203", "CS204", "CS301")));
    }

    @Test
    void rejectsForeignCourseBeforeReadingItsSheet() throws Exception {
        Cookie teacher = login("T1001", "123456", "TEACHER");
        Cookie otherTeacher = login("T1002", "123456", "TEACHER");
        long foreignId = courseId(otherTeacher, "/api/courses", "CS202", "id");
        MvcResult result = mvc.perform(get("/api/courses/{courseId}/sheets/{classId}", foreignId, 2).cookie(teacher))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_COURSE"))
                .andExpect(jsonPath("$.details").isEmpty())
                .andReturn();
        assertThat(body(result)).doesNotContain("CS202", "操作系统", "studentNo", "score");
    }

    @Test
    void unknownAccountAndIncorrectPasswordHaveIdenticalErrors() throws Exception {
        MvcResult unknown = invalidLogin("T9999");
        MvcResult incorrect = invalidLogin("T1001");
        assertThat(body(unknown)).isEqualTo(body(incorrect));
    }

    @Test
    void bodyQueryAndHeadersCannotDeclareAnIdentity() throws Exception {
        mvc.perform(get("/api/courses").param("userId", "1").param("role", "TEACHER")
                        .header("X-User-Id", "1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"TEACHER\",\"userId\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_UNAUTHENTICATED"));
        Cookie student = login("24068240101", "240101", "STUDENT");
        mvc.perform(get("/api/courses").cookie(student).param("role", "TEACHER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN_ROLE"));
    }

    @Test
    void studentReceivesOnlyEnrolledCoursesAndOwnConfirmedScore() throws Exception {
        Cookie student = login("24068240101", "240101", "STUDENT");
        mvc.perform(get("/api/student/courses").cookie(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", org.hamcrest.Matchers.hasItems("CS201", "CS203", "CS204", "CS301")))
                .andExpect(jsonPath("$[0].failed").doesNotHaveJsonPath());
        long ownCourse = courseId(student, "/api/student/courses", "CS203", "courseId");
        MvcResult confirmed = mvc.perform(get("/api/student/courses/{courseId}/grade", ownCourse).cookie(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true))
                .andExpect(jsonPath("$.score").value(88))
                .andReturn();
        MvcResult withOtherStudent = mvc.perform(get("/api/student/courses/{courseId}/grade", ownCourse)
                        .param("studentId", "24068240102").param("userId", "4").cookie(student))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(body(confirmed)).isEqualTo(body(withOtherStudent));

        Cookie noEnrollment = login("24068240203", "240203", "STUDENT");
        mvc.perform(get("/api/student/courses").cookie(noEnrollment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/student/courses/{courseId}/grade", ownCourse).cookie(noEnrollment))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void draftZeroRemainsUnpublishedButConfirmedZeroIsReturned() throws Exception {
        Cookie draftStudent = login("24068240201", "240201", "STUDENT");
        long draftCourse = courseId(draftStudent, "/api/student/courses", "CS201", "courseId");
        mvc.perform(get("/api/student/courses/{courseId}/grade", draftCourse).cookie(draftStudent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(false))
                .andExpect(jsonPath("$.score").value(nullValue()))
                .andExpect(jsonPath("$.confirmedAt").value(nullValue()));

        Cookie confirmedStudent = login("24068240202", "240202", "STUDENT");
        long confirmedCourse = courseId(confirmedStudent, "/api/student/courses", "CS202", "courseId");
        mvc.perform(get("/api/student/courses/{courseId}/grade", confirmedCourse).cookie(confirmedStudent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true))
                .andExpect(jsonPath("$.score").value(0));
    }

    @Test
    void expiredSessionCannotReadIdentityOrGrades() throws Exception {
        Cookie student = login("24068240101", "240101", "STUDENT");
        sessionClock.set(START.plus(Duration.ofHours(8)));
        mvc.perform(get("/api/auth/me").cookie(student))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_UNAUTHENTICATED"));
        mvc.perform(get("/api/student/courses").cookie(student))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void logoutRevokesEvenAReplayedCookie() throws Exception {
        Cookie student = login("24068240101", "240101", "STUDENT");
        MvcResult logout = mvc.perform(post("/api/auth/logout").cookie(student))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(sessionCookie(logout).getMaxAge()).isZero();
        mvc.perform(get("/api/auth/me").cookie(student))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_UNAUTHENTICATED"));
    }

    private Cookie login(String username, String password, String role) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value(role))
                .andExpect(jsonPath("$.password").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath())
                .andReturn();
        MockCookie cookie = sessionCookie(result);
        assertThat(cookie.getName()).isEqualTo(COOKIE);
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/");
        return cookie;
    }

    private MvcResult invalidLogin(String username) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "wrong123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();
    }

    private long courseId(Cookie cookie, String path, String code, String idField) throws Exception {
        MvcResult result = mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andReturn();
        for (JsonNode course : json.readTree(body(result))) {
            if (code.equals(course.path("code").asText())) {
                return course.path(idField).asLong();
            }
        }
        throw new AssertionError("测试库缺少种子课程 " + code);
    }

    private static MockCookie sessionCookie(MvcResult result) {
        String value = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(value != null).as("API 应返回会话 Cookie").isTrue();
        return MockCookie.parse(value);
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TimeConfiguration {
        @Bean
        MutableClock testSessionClock() {
            return new MutableClock(new AtomicReference<>(START), ZoneOffset.UTC);
        }
    }

    /** 用可控时钟命中过期边界，测试无需等待会话真实超时。 */
    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;
        private final ZoneId zone;

        MutableClock(AtomicReference<Instant> now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        void set(Instant value) {
            now.set(value);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(now, zone);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
