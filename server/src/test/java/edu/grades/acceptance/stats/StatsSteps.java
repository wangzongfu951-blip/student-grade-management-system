package edu.grades.acceptance.stats;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import jakarta.servlet.http.Cookie;

import java.util.Map;

import static edu.grades.acceptance.shared.AcceptanceFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

public class StatsSteps {
    private final AcceptanceCase scenario;
    private JsonNode selectedStats;
    private Cookie otherTeacher;

    public StatsSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Given("{string} 有 6 名成员：2401 班 5 人、2402 班 1 人")
    public void baselineEnrollment(String code) {
        assertThat(scenario.jdbc().queryForList("""
            SELECT COUNT(*) FROM enrollment WHERE course_id = ? AND status = 'ACTIVE'
            GROUP BY group_class_id ORDER BY COUNT(*) DESC
            """, Integer.class, scenario.courseId(code))).containsExactly(5, 1);
    }

    @Given("2401 班成绩为：78、55、92、未录入、未录入")
    public void baseGroupOne() {
        String path = scenario.sheetPath(scenario.courseId("CS201"), scenario.classId(CLASS_ONE));
        JsonNode result = scenario.call("GET", path, scenario.teacher(), null);
        assertThat(rows(result.path("rows"))).extracting(row -> row.path("score").isNull() ? null : row.path("score").asInt())
            .containsExactly(78, 55, 92, null, null);
    }

    @Given("2402 班成绩为：0")
    public void baseGroupTwo() {
        String path = scenario.sheetPath(scenario.courseId("CS201"), scenario.classId(CLASS_TWO));
        JsonNode result = scenario.call("GET", path, scenario.teacher(), null);
        assertThat(rows(result.path("rows"))).extracting(row -> row.path("score").asInt(-1)).containsExactly(0);
    }

    @When("王老师查看 {string} 的统计")
    public void stats(String code) {
        selectedStats = scenario.call("GET", path(code), scenario.teacher(), null);
    }

    @When("王老师查看统计")
    public void baseStats() {
        stats("CS201");
    }

    @Then("totalStudents 为 {int}")
    public void courseTotal(int count) {
        assertThat(selectedStats.path("totalStudents").asInt(-1)).isEqualTo(count);
    }

    @Then("total 为 {int}")
    public void groupTotal(int count) {
        assertThat(selectedStats.path("total").asInt(-1)).isEqualTo(count);
    }

    @Then("unentered 为 {int}")
    public void unentered(int count) {
        assertThat(selectedStats.path("unentered").asInt(-1)).isEqualTo(count);
    }

    @Then("failed 为 {int}")
    public void failed(int count) {
        assertThat(selectedStats.path("failed").asInt(-1)).isEqualTo(count);
    }

    @Then("分班明细中 {int} 班为 total {int}、unentered {int}、failed {int}")
    public void groupCounts(int groupNo, int total, int unentered, int failed) {
        JsonNode value = group("软件工程 " + groupNo + " 班");
        assertThat(value.path("total").asInt(-1)).isEqualTo(total);
        assertThat(value.path("unentered").asInt(-1)).isEqualTo(unentered);
        assertThat(value.path("failed").asInt(-1)).isEqualTo(failed);
    }

    @Given("{string} 的 2402 班 3 名学生全部未录入")
    public void allUnentered(String code) {
        long courseId = scenario.courseId(code);
        String course = "/api/courses/" + courseId;
        for (String username : new String[]{"24068240202", "24068240203"}) {
            scenario.call("POST", course + "/students", scenario.teacher(), Map.of("studentNo", username));
            assertThat(scenario.status()).isEqualTo(201);
        }
        setDraftScore(scenario, code, CLASS_TWO, "24068240201", null);
    }

    @When("王老师查看该班统计")
    public void selectedGroup() {
        baseStats();
        selectedStats = group(CLASS_TWO);
    }

    @Then("未录入被计为不及格的情况不出现")
    public void unenteredDoesNotFail() {
        assertThat(selectedStats.path("unentered").asInt()).isEqualTo(selectedStats.path("total").asInt());
        failed(0);
    }

    @Given("2401 班成绩已确认、2402 班仍为草稿")
    public void mixedGroups() {
        publish(scenario, "CS201", CLASS_ONE, scenario.teacher(), FIRST_STUDENT, 78);
    }

    @Then("分班明细中 2401 班的 sheetStatus 为 {string}")
    public void classOneStatus(String status) {
        assertThat(group(CLASS_ONE).path("sheetStatus").asText()).isEqualTo(status);
    }

    @Then("2402 班的 sheetStatus 为 {string}")
    public void classTwoStatus(String status) {
        assertThat(group(CLASS_TWO).path("sheetStatus").asText()).isEqualTo(status);
    }

    @Then("课程级数字为两班之和")
    public void totalsMatch() {
        var classes = rows(scenario.result().path("classes"));
        assertThat(classes).hasSize(2);
        for (var field : Map.of("totalStudents", "total", "unentered", "unentered", "failed", "failed").entrySet()) {
            int sum = classes.stream().mapToInt(group -> group.path(field.getValue()).asInt()).sum();
            assertThat(scenario.result().path(field.getKey()).asInt()).isEqualTo(sum);
        }
    }

    @Given("某学生成绩为 {int}")
    public void boundary(int score) {
        setDraftScore(scenario, "CS201", CLASS_ONE, FIRST_STUDENT, score);
        setDraftScore(scenario, "CS201", CLASS_ONE, "24068240102", 59);
    }

    @Then("该学生不计入 failed")
    public void passAtSixty() {
        groupCounts(2401, 5, 2, 1);
    }

    @Then("成绩为 59 的学生计入 failed")
    public void failAtFiftyNine() {
        // 2401 的三条有效成绩为 60、59、92，因此唯一一次不及格来自 59。
        groupCounts(2401, 5, 2, 1);
    }

    @Given("教师 {string}（李老师）已登录")
    public void liSignIn(String username) {
        otherTeacher = scenario.login(username, "123456");
        assertThat(scenario.status()).isEqualTo(200);
    }

    @When("李老师查看王老师的 {string} 统计")
    public void foreignStats(String code) {
        assertThat(otherTeacher).isNotNull();
        scenario.call("GET", path(code), otherTeacher, null);
    }

    @Then("响应中不返回任何人数与分数分布")
    public void noPrivateStatistics() {
        assertThat(scenario.result().toString()).doesNotContain("totalStudents", "unentered", "failed", "classes", "CS201");
    }

    private JsonNode group(String name) {
        return rows(scenario.result().path("classes")).stream()
            .filter(value -> value.path("className").asText().equals(name)).findFirst().orElseThrow();
    }

    private String path(String code) {
        return "/api/courses/" + scenario.courseId(code) + "/stats";
    }
}
