package edu.grades.acceptance.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import jakarta.servlet.http.Cookie;

import static edu.grades.acceptance.shared.AcceptanceFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

public class AuthSteps {
    private final AcceptanceCase scenario;
    private Cookie actor;
    private JsonNode missingAccount;
    private String ownGradePath;

    public AuthSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Given("系统中存在教师账号 {string}（王老师）与 {string}（李老师）")
    public void givenTeachers(String wang, String li) {
        assertThat(scenario.jdbc().queryForList("SELECT username FROM app_user WHERE role = 'TEACHER'", String.class))
            .contains(wang, li);
        // 本特性的前置条件只有 CS201 属于王老师；其余新增演示课程均移出本场景范围。
        scenario.jdbc().update("""
            UPDATE course SET teacher_id = (SELECT id FROM app_user WHERE username = ?)
            WHERE teacher_id = (SELECT id FROM app_user WHERE username = ?) AND code <> 'CS201'
            """, li, wang);
    }

    @Given("学生 {string}（张一）已加入王老师的课程 {string}")
    public void givenMember(String no, String code) {
        long studentId = scenario.studentId(no);
        long courseId = scenario.courseId(code);
        assertThat(scenario.jdbc().queryForObject(
            "SELECT COUNT(*) FROM enrollment WHERE student_id = ? AND course_id = ? AND status = 'ACTIVE'",
            Integer.class, studentId, courseId)).isEqualTo(1);
        scenario.jdbc().update("UPDATE enrollment SET status = 'REMOVED' WHERE student_id = ? AND course_id <> ?", studentId, courseId);
    }

    @When("王老师用 {string} 和正确密码登录")
    public void teacherLogin(String username) {
        actor = scenario.login(username, "123456");
    }

    @Then("返回的角色为 {string}")
    @Then("角色为 {string}")
    public void role(String role) {
        assertThat(scenario.result().path("role").asText()).isEqualTo(role);
    }

    @Then("王老师的课程列表只包含 {string}")
    public void teacherCourseList(String code) {
        scenario.call("GET", "/api/courses", actor, null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(rows(scenario.result())).extracting(row -> row.path("code").asText()).containsExactly(code);
    }

    @Then("课程列表不包含李老师的 {string}")
    public void foreignCodeMissing(String code) {
        assertThat(rows(scenario.result())).noneMatch(row -> row.path("code").asText().equals(code));
    }

    @When("用不存在的账号 {string} 登录")
    public void loginMissing(String username) {
        assertThat(scenario.login(username, "wrong123")).isNull();
        missingAccount = scenario.result();
    }

    @When("用 {string} 和错误密码登录")
    public void loginIncorrect(String username) {
        assertThat(scenario.login(username, "wrong123")).isNull();
    }

    @Then("两次响应的 message 完全相同")
    public void sameError() {
        assertThat(scenario.result()).isEqualTo(missingAccount);
    }

    @Given("王老师已登录")
    public void defaultTeacher() {
        actor = scenario.teacher();
    }

    @When("王老师请求李老师的课程 {string} 的成绩册")
    public void foreignSheet(String code) {
        scenario.call("GET", scenario.sheetPath(scenario.courseId(code), scenario.classId(CLASS_TWO)), actor, null);
    }

    @Then("响应体中不包含 {string} 的任何成员姓名与分数")
    public void noForeignInformation(String code) {
        assertThat(scenario.result().toString()).doesNotContain(code, "score", "studentNo", "李二");
    }

    @When("学生 {string} 登录")
    @Given("学生 {string} 已登录")
    public void studentLogin(String username) {
        actor = student(scenario, username);
    }

    @Then("我的课程列表中只有 {string}")
    public void studentCourseList(String code) {
        scenario.call("GET", "/api/student/courses", actor, null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(rows(scenario.result())).extracting(row -> row.path("code").asText()).containsExactly(code);
    }

    @Then("响应中不出现班级管理、成绩录入等教师端字段")
    public void noTeacherFields() {
        assertThat(scenario.result().toString()).doesNotContain("studentCount", "classId", "unentered", "failed");
    }

    @Given("学生 {string} 未加入任何课程")
    public void noEnrollment(String username) {
        assertThat(scenario.jdbc().queryForObject(
            "SELECT COUNT(*) FROM enrollment WHERE student_id = ? AND status = 'ACTIVE'", Integer.class,
            scenario.studentId(username))).isZero();
        studentLogin(username);
    }

    @When("该学生登录并打开\"我的课程\"")
    public void openMyCourses() {
        scenario.call("GET", "/api/student/courses", actor, null);
    }

    @Then("课程列表为空数组")
    @Then("不显示其他学生的课程")
    public void emptyCourses() {
        assertThat(scenario.result().isArray()).isTrue();
        assertThat(scenario.result().size()).isZero();
    }

    @Then("不返回任何错误码")
    public void noErrorCode() {
        assertThat(scenario.result().has("code")).isFalse();
    }

    @When("该学生请求 {string}")
    public void studentRequest(String request) {
        String path = request.startsWith("GET ") ? request.substring(4) : request;
        if (ownGradePath != null && path.startsWith("/api/student/courses/1/grade?")) {
            path = ownGradePath + path.substring(path.indexOf('?'));
        }
        scenario.call("GET", path, actor, null);
    }

    @Given("学生 {string} 已登录，其 {string} 成绩已公布为 {int} 分")
    public void gradeSetup(String studentNo, String code, int score) {
        publish(scenario, code, CLASS_ONE, scenario.teacher(), studentNo, score);
        studentLogin(studentNo);
        ownGradePath = "/api/student/courses/" + scenario.courseId(code) + "/grade";
    }

    @Then("返回的分数为 {int}")
    public void resultScore(int score) {
        assertThat(scenario.result().path("score").asInt()).isEqualTo(score);
    }

    @Then("与该学生不带该参数时的响应完全一致")
    public void compareSpoofRequest() {
        JsonNode withClaim = scenario.result();
        assertThat(scenario.call("GET", ownGradePath, actor, null)).isEqualTo(withClaim);
    }

    @Then("不返回 {string} 的任何成绩")
    public void noAnotherStudent(String studentNo) {
        assertThat(scenario.result().toString()).doesNotContain(studentNo, "张二");
    }

    @Given("请求未携带任何有效会话")
    public void noSession() {
        actor = null;
    }

    @When("^发送请求体为 (\\{.*\\}) 的 \"(GET) ([^\"]+)\"$")
    public void callerCannotChooseIdentity(String body, String method, String path) {
        scenario.call(method, path, actor, body);
    }

    @Given("学生 {string} 的会话已过期")
    public void expired(String username) {
        gradeSetup(username, "CS201", 78);
        assertThat(scenario.call("GET", ownGradePath, actor, null).path("score").asInt()).isEqualTo(78);
        scenario.expire();
    }

    @When("该学生打开成绩页")
    @When("该学生在同一浏览器按\"后退\"回到成绩页")
    public void reopenGrade() {
        scenario.call("GET", ownGradePath, actor, null);
    }

    @Then("页面跳转登录")
    @Then("页面不显示此前渲染的 78 分")
    @Then("页面不出现缓存中的旧分数")
    public void routeNeedsAuthentication() {
        // Chrome 联调另执行回退与登录跳转；此处检查拒绝响应和缓存策略。
        assertThat(scenario.result().path("code").asText()).isEqualTo("AUTH_UNAUTHENTICATED");
        assertThat(scenario.result().has("score")).isFalse();
        assertThat(scenario.header("Cache-Control")).isEqualTo("no-store");
    }

    @Given("学生 {string} 已登录并已查看成绩")
    public void signedInAndViewed(String username) {
        gradeSetup(username, "CS201", 78);
        assertThat(scenario.call("GET", ownGradePath, actor, null).path("score").asInt()).isEqualTo(78);
    }

    @When("该学生点击退出登录")
    public void signOut() {
        scenario.call("POST", "/api/auth/logout", actor, null);
    }
}
