package edu.grades.acceptance.grade;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** 将成绩验收场景映射到真实 MVC、会话和事务中的 MySQL 状态。 */
public class GradeSteps {
    private static final String CLASS_01 = "软件工程 2401 班";
    private static final String CLASS_02 = "软件工程 2402 班";
    private static final String S1 = "24068240101";
    private static final String S2 = "24068240102";
    private static final String S3 = "24068240103";
    private static final String S4 = "24068240104";
    private static final String S5 = "24068240105";
    private static final String OTHER_STUDENT = "24068240201";
    private static final int WINDOW_A_SCORE = 81;
    private static final int WINDOW_B_SCORE = 87;

    private final AcceptanceCase scenario;
    private long courseId;
    private long firstClass;
    private Cookie reloggedTeacher;
    private Map<String, Integer> priorScores;
    private LocalDateTime priorConfirmedAt;
    private int firstSaveStatus;
    private int secondSaveStatus;
    private int firstSavedCount;
    private int secondSavedCount;
    private boolean temporaryGradeTable;

    public GradeSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Given("课程 {string} 的 {string} 有 {int} 名学生")
    public void sheetFixture(String courseName, String className, int count) {
        courseId = scenario.courseId(courseName.split(" ", 2)[0]);
        firstClass = scenario.classId(className);
        assertThat(scores(firstClass)).hasSize(count);
    }

    @Given("该班草稿成绩为：张一 78、张二 55、张三 92、张四 未录入、张五 未录入")
    public void seedDraft() {
        assertOriginalScores();
    }

    @Given("该班成绩册状态为 {string}，version 为 {int}")
    public void versionFixture(String status, int version) {
        assertThat(sheetStatus(firstClass)).isEqualTo(status);
        scenario.jdbc().update("UPDATE grade_sheet SET version = ? WHERE id = ?", version, sheetId(firstClass));
    }

    @When("王老师打开 {string} 的 {string} 录入页")
    public void openGradeSheet(String course, String name) {
        assertThat(scenario.courseId(course)).isEqualTo(courseId);
        fetch(scenario.classId(name));
    }

    @Then("返回 {int} 行学生，按学号升序")
    public void sortedRows(int count) {
        List<String> numbers = elements(scenario.result().path("rows")).stream()
            .map(row -> row.path("studentNo").asText()).toList();
        assertThat(numbers).hasSize(count).isSorted();
    }

    @Given("张四与张五仍为未录入")
    public void studentsStillUnentered() {
        assertThat(scores(firstClass)).containsEntry(S4, null).containsEntry(S5, null);
    }

    @Then("张四与张五的 score 为 null")
    public void responseUnentered() {
        assertThat(responseRow(S4).path("score").isNull()).isTrue();
        assertThat(responseRow(S5).path("score").isNull()).isTrue();
    }

    @Then("名单中不出现 {string} 的学生")
    public void excludesOtherClass(String className) {
        List<String> names = elements(scenario.result().path("rows")).stream()
            .map(row -> row.path("studentNo").asText()).toList();
        assertThat(names).doesNotContainAnyElementsOf(scores(scenario.classId(className)).keySet());
    }

    @When("王老师提交保存，其中张二的成绩为 {int}")
    public void invalidInput(int value) {
        priorScores = scores(firstClass);
        // 同时提交另一条合法修改，用来检查失败是否整笔回滚。
        save(firstClass, latestVersion(firstClass), item(S1, 79), item(S2, value));
    }

    @Then("错误详情包含学号 {string}、姓名 {string}、非法值 {int}")
    public void invalidDetails(String studentNo, String name, int value) {
        JsonNode detail = issue(studentNo);
        assertThat(detail.path("name").asText()).isEqualTo(name);
        assertThat(detail.path("value").decimalValue()).isEqualByComparingTo(Integer.toString(value));
    }

    @Then("本次提交的任何一行都未写入数据库")
    public void noPartialSave() {
        assertThat(scores(firstClass)).isEqualTo(priorScores);
        assertThat(latestVersion(firstClass)).isEqualTo(3);
    }

    @When("王老师提交张三的成绩为 {double}")
    public void submitFraction(double value) {
        save(firstClass, latestVersion(firstClass), item(S3, BigDecimal.valueOf(value)));
    }

    @Given("张一的成绩当前为 {int}")
    public void beforeClear(int value) {
        assertThat(scores(firstClass)).containsEntry(S1, value);
    }

    @When("王老师把张一的成绩清空并保存")
    public void clearScore() {
        save(firstClass, latestVersion(firstClass), item(S1, null));
    }

    @Then("张一的 score 为 null")
    public void clearedToNull() {
        fetch(firstClass);
        assertThat(responseRow(S1).path("score").isNull()).isTrue();
    }

    @Then("张一的成绩不显示为 0")
    public void zeroNotSubstituted() {
        assertThat(responseRow(S1).path("score").isNumber()).isFalse();
    }

    @Given("该班 {int} 人中已填 {int} 人")
    public void partiallyEntered(int total, int entered) {
        Map<String, Integer> current = scores(firstClass);
        assertThat(current).hasSize(total);
        assertThat(current.values().stream().filter(score -> score != null).count()).isEqualTo(entered);
    }

    @When("^王老师(?:点击阶段性保存|保存草稿成功)$")
    public void saveDraft() {
        save(firstClass, latestVersion(firstClass), currentItems(firstClass));
    }

    @Then("返回 saved 为 {int}、empty 为 {int}")
    public void saveCounters(int saved, int empty) {
        assertThat(scenario.result().path("saved").asInt(-1)).isEqualTo(saved);
        assertThat(scenario.result().path("empty").asInt(-1)).isEqualTo(empty);
    }

    @Then("返回的 version 为 {int}")
    public void returnedVersion(int version) {
        assertThat(scenario.result().path("version").asInt(-1)).isEqualTo(version);
    }

    @When("王老师退出后重新打开该页")
    public void reopenAfterSignOut() {
        scenario.call("POST", "/api/auth/logout", teacher(), null);
        assertThat(scenario.status()).isEqualTo(204);
        reloggedTeacher = scenario.login("T1001", "123456");
        fetch(firstClass);
    }

    @Then("{int} 个分数仍在原位，张四与张五仍为未录入")
    public void retainedAfterReopen(int scoresCount) {
        assertThat(elements(scenario.result().path("rows")).stream()
            .filter(row -> row.path("score").isNumber()).count()).isEqualTo(scoresCount);
        assertThat(responseRow(S1).path("score").asInt(-1)).isEqualTo(78);
        assertThat(responseRow(S2).path("score").asInt(-1)).isEqualTo(55);
        assertThat(responseRow(S3).path("score").asInt(-1)).isEqualTo(92);
        responseUnentered();
    }

    @Then("学生 {string} 查询 {string}")
    public void studentReads(String studentNo, String code) {
        Cookie student = scenario.login(studentNo, studentNo.substring(studentNo.length() - 6));
        scenario.call("GET", "/api/student/courses/" + scenario.courseId(code) + "/grade", student, null);
        assertThat(scenario.status()).isEqualTo(200);
    }

    @Then("返回 published 为 false")
    public void unpublished() {
        assertThat(scenario.result().path("published").isBoolean()).isTrue();
        assertThat(scenario.result().path("published").booleanValue()).isFalse();
    }

    @Then("返回的 score 为 null")
    public void unpublishedNullScore() {
        assertThat(scenario.result().path("score").isNull()).isTrue();
    }

    @Then("响应中不出现 {int} 这个数字")
    public void noLeakedScore(int value) {
        assertThat(scenario.result().toString()).doesNotContain(Integer.toString(value));
    }

    @When("王老师连续两次保存完全相同的成绩")
    public void repeatSave() {
        GradeInput[] inputs = currentItems(firstClass);
        save(firstClass, latestVersion(firstClass), inputs);
        firstSaveStatus = scenario.status();
        firstSavedCount = scenario.result().path("saved").asInt(-1);
        save(firstClass, latestVersion(firstClass), inputs);
        secondSaveStatus = scenario.status();
        secondSavedCount = scenario.result().path("saved").asInt(-1);
    }

    @Then("两次响应状态码均为 {int}")
    public void bothSaveStatus(int status) {
        assertThat(firstSaveStatus).isEqualTo(status);
        assertThat(secondSaveStatus).isEqualTo(status);
    }

    @Then("两次返回的 saved 相同")
    public void saveCountsMatch() {
        assertThat(firstSavedCount).isGreaterThanOrEqualTo(0).isEqualTo(secondSavedCount);
    }

    @Then("成绩表中不产生重复记录")
    public void gradeRowsRemainUnique() {
        assertThat(scenario.jdbc().queryForObject("""
            SELECT COUNT(*) - COUNT(DISTINCT student_id) FROM grade WHERE sheet_id = ?
            """, Integer.class, sheetId(firstClass))).isZero();
    }

    @Given("该班 {int} 人全部未录入")
    public void unenterAll(int count) {
        scenario.jdbc().update("UPDATE grade SET score = NULL WHERE sheet_id = ?", sheetId(firstClass));
        partiallyEntered(count, 0);
    }

    @Then("成绩册状态仍为 {string}")
    public void stillDraft(String status) {
        assertThat(sheetStatus(firstClass)).isEqualTo(status);
    }

    @Given("张四补录 {int}、张五补录 {int}，且已保存")
    public void completeDraft(int fourth, int fifth) {
        save(firstClass, latestVersion(firstClass), item(S4, fourth), item(S5, fifth));
        assertThat(scenario.status()).isEqualTo(200);
    }

    @When("^王老师(?:点击最终确认并二次确认|点击最终确认|再次点击最终确认)$")
    public void confirmFirstClass() {
        confirm(firstClass);
    }

    @Then("^(?:返回 )?status 为 \"([^\"]+)\"$")
    public void responseStatus(String status) {
        assertThat(scenario.result().path("status").asText()).isEqualTo(status);
    }

    @Then("返回 confirmedAt 非空")
    public void confirmationTimeReturned() {
        assertThat(scenario.result().path("confirmedAt").isTextual()).isTrue();
        assertThat(scenario.result().path("confirmedAt").textValue()).isNotBlank();
    }

    @Then("学生 {string} 查询时 published 为 true 且 score 为 {int}")
    public void studentReadsPublished(String studentNo, int score) {
        studentReads(studentNo, "CS201");
        assertThat(scenario.result().path("published").booleanValue()).isTrue();
        assertThat(scenario.result().path("score").asInt(-1)).isEqualTo(score);
    }

    @Then("message 中包含未录入人数 {int}")
    public void incompleteMessage(int count) {
        assertThat(scenario.result().path("message").asText()).contains(Integer.toString(count));
    }

    @Then("详情逐条包含 {string} 张四 与 {string} 张五")
    public void incompleteStudents(String fourth, String fifth) {
        assertThat(issue(fourth).path("name").asText()).isEqualTo("张四");
        assertThat(issue(fifth).path("name").asText()).isEqualTo("张五");
        assertThat(elements(scenario.result().path("details"))).hasSize(2);
    }

    @Then("每条的 reason 为 {string}")
    public void incompleteReasons(String reason) {
        assertThat(elements(scenario.result().path("details")))
            .isNotEmpty().allSatisfy(detail -> assertThat(detail.path("reason").asText()).isEqualTo(reason));
    }

    @Then("学生端仍显示未公布")
    public void stillUnpublished() {
        studentReads(S1, "CS201");
        unpublished();
        unpublishedNullScore();
    }

    @Given("成绩表中张二的成绩被写为 {int}（历史脏数据）")
    public void legacyInvalidFixture(int score) {
        priorScores = scores(firstClass);
        long id = sheetId(firstClass);
        // 仅当前 JDBC 连接能看到这张临时表，保留实际迁移中的 CHECK 约束。
        scenario.jdbc().execute("""
            CREATE TEMPORARY TABLE grade (
                sheet_id BIGINT UNSIGNED NOT NULL, student_id BIGINT UNSIGNED NOT NULL, score DECIMAL(5,2) NULL,
                zero_reason VARCHAR(16) NULL, regular_score DECIMAL(5,2) NULL, attendance_score DECIMAL(5,2) NULL,
                final_score DECIMAL(5,2) NULL, other_score DECIMAL(5,2) NULL
            ) ENGINE=InnoDB
            """);
        temporaryGradeTable = true;
        priorScores.forEach((number, value) -> scenario.jdbc().update(
            "INSERT INTO grade (sheet_id, student_id, score) VALUES (?, ?, ?)",
            id, scenario.studentId(number), S2.equals(number) ? Integer.valueOf(score) : value));
    }

    @After(order = 10)
    public void dropLegacyFixture() {
        if (temporaryGradeTable) {
            scenario.jdbc().execute("DROP TEMPORARY TABLE grade");
        }
    }

    @Then("详情中张二的 reason 为 {string} 且 value 为 {int}")
    public void invalidConfirmedIssue(String reason, int value) {
        assertThat(issue(S2).path("reason").asText()).isEqualTo(reason);
        assertThat(issue(S2).path("value").decimalValue()).isEqualByComparingTo(Integer.toString(value));
    }

    @Then("其余 {int} 名学生的成绩保持不变")
    public void unchangedOtherStudents(int count) {
        Map<String, Integer> current = scores(firstClass);
        current.remove(S2);
        priorScores.remove(S2);
        assertThat(current).hasSize(count).isEqualTo(priorScores);
    }

    @Given("该班成绩已确认")
    public void confirmFixture() {
        completeDraft(88, 61);
        confirm(firstClass);
        assertThat(scenario.status()).isEqualTo(200);
        priorConfirmedAt = confirmedTime(firstClass);
        priorScores = scores(firstClass);
    }

    @Given("{string} 成绩已确认")
    public void confirmNamedFixture(String name) {
        assertThat(name).isEqualTo(CLASS_01);
        confirmFixture();
    }

    @Then("confirmedAt 不变")
    public void confirmationTimeUnchanged() {
        assertThat(confirmedTime(firstClass)).isNotNull().isEqualTo(priorConfirmedAt);
    }

    @Given("{string} 的 {string} 尚无任何成员")
    public void emptyClassFixture(String code, String group) {
        assertThat(scenario.courseId(code)).isEqualTo(courseId);
        long id = scenario.classId(group);
        scenario.jdbc().update("DELETE FROM grade WHERE sheet_id = ?", sheetId(id));
        scenario.jdbc().update("DELETE FROM enrollment WHERE course_id = ? AND group_class_id = ?", courseId, id);
        assertThat(scores(id)).isEmpty();
    }

    @When("王老师确认该班成绩")
    public void confirmEmptySecondClass() {
        confirm(secondClass());
    }

    @When("王老师再次打开该班录入页")
    public void openConfirmedSheet() {
        fetch(firstClass);
    }

    @Then("^页面(?:无可编辑的分数输入框|不显示\"阶段性保存\"与\"最终确认\"按钮)$")
    public void lockedStateForBrowser() {
        // Cucumber 在 MVC 层校验前端渲染所用的状态，页面行为由 Chrome 联调验证。
        responseStatus("CONFIRMED");
    }

    @When("直接调用保存接口提交张一为 {int}")
    public void overrideAfterConfirm(int score) {
        save(firstClass, latestVersion(firstClass), item(S1, score));
    }

    @Then("张一的成绩仍为 {int}")
    public void scoreUnchangedAfterConfirm(int score) {
        assertThat(scores(firstClass)).containsEntry(S1, score);
    }

    @Given("{string} 已确认、{string} 仍为草稿")
    public void splitStatus(String first, String second) {
        confirmNamedFixture(first);
        assertThat(sheetStatus(scenario.classId(second))).isEqualTo("DRAFT");
    }

    @When("王老师修改并保存 {string} 的成绩")
    public void saveSecondGroup(String name) {
        long id = scenario.classId(name);
        save(id, latestVersion(id), item(OTHER_STUDENT, 66));
    }

    @Then("{string} 的成绩保存成功")
    public void secondGroupSaved(String number) {
        assertThat(scores(secondClass())).containsEntry(number, 66);
    }

    @Then("{string} 的成绩与确认状态均未改变")
    public void firstGroupUnchanged(String group) {
        long id = scenario.classId(group);
        assertThat(sheetStatus(id)).isEqualTo("CONFIRMED");
        assertThat(confirmedTime(id)).isEqualTo(priorConfirmedAt);
        assertThat(scores(id)).isEqualTo(priorScores);
    }

    @Given("两个窗口都读到 version 为 {int}")
    public void bothWindowsRead(int version) {
        fetch(firstClass);
        returnedVersion(version);
        fetch(firstClass);
        returnedVersion(version);
    }

    @When("窗口 A 保存成功，version 变为 {int}")
    public void firstWindowSaves(int version) {
        save(firstClass, version - 1, item(S1, WINDOW_A_SCORE));
        assertThat(scenario.status()).isEqualTo(200);
        returnedVersion(version);
    }

    @When("^窗口 B 以 expectedVersion (\\d+) (?:提交保存|重新提交)$")
    public void secondWindowSaves(int expectedVersion) {
        save(firstClass, expectedVersion, item(S1, WINDOW_B_SCORE));
    }

    @Then("窗口 B 的响应状态码为 {int}")
    public void secondWindowStatus(int status) {
        assertThat(scenario.status()).isEqualTo(status);
    }

    @Then("详情中 currentVersion 为 {int}")
    public void versionConflictShowsLatestVersion(int version) {
        assertThat(scenario.result().path("details").path(0).path("currentVersion").asInt(-1)).isEqualTo(version);
    }

    @Then("详情中 changedStudents 包含窗口 A 改动的学号")
    public void versionConflictShowsChangedStudent() {
        assertThat(elements(scenario.result().path("details").path(0).path("changedStudents")))
            .extracting(JsonNode::asText).contains(S1);
    }

    @Then("数据库中保存的是窗口 A 的分数")
    public void firstSaveWins() {
        assertThat(scores(firstClass)).containsEntry(S1, WINDOW_A_SCORE);
    }

    @Given("窗口 B 收到版本冲突")
    public void getConflictForRetry() {
        firstWindowSaves(4);
        secondWindowSaves(3);
        secondWindowStatus(409);
        assertThat(scenario.result().path("code").asText()).isEqualTo("SHEET_VERSION_CONFLICT");
    }

    @When("窗口 B 刷新页面，读到 version 为 {int}")
    public void reloadVersion(int version) {
        fetch(firstClass);
        returnedVersion(version);
    }

    @Then("窗口 B 的修改生效")
    public void secondSaveAfterReload() {
        assertThat(scores(firstClass)).containsEntry(S1, WINDOW_B_SCORE);
    }

    @When("王老师同时保存 {string} 与 {string} 的成绩")
    public void independentClassVersions(String first, String second) {
        long firstId = scenario.classId(first);
        long secondId = scenario.classId(second);
        // 两个窗口各自在提交前读取版本，随后按这两个独立版本发送写请求。
        int firstVersion = latestVersion(firstId);
        int secondVersion = latestVersion(secondId);
        save(firstId, firstVersion, item(S1, WINDOW_A_SCORE));
        firstSaveStatus = scenario.status();
        save(secondId, secondVersion, item(OTHER_STUDENT, 66));
        secondSaveStatus = scenario.status();
    }

    @Then("不存在误报的版本冲突")
    public void noFalseVersionConflict() {
        bothSaveStatus(200);
        assertThat(scores(firstClass)).containsEntry(S1, WINDOW_A_SCORE);
        assertThat(scores(secondClass())).containsEntry(OTHER_STUDENT, 66);
    }

    private void assertOriginalScores() {
        assertThat(scores(firstClass))
            .containsEntry(S1, 78).containsEntry(S2, 55).containsEntry(S3, 92)
            .containsEntry(S4, null).containsEntry(S5, null);
    }

    private Cookie teacher() {
        return reloggedTeacher == null ? scenario.teacher() : reloggedTeacher;
    }

    private long secondClass() {
        return scenario.classId(CLASS_02);
    }

    private void fetch(long classId) {
        scenario.call("GET", scenario.sheetPath(courseId, classId), teacher(), null);
        assertThat(scenario.status()).isEqualTo(200);
    }

    private void save(long classId, int version, GradeInput... items) {
        scenario.call("PUT", scenario.sheetPath(courseId, classId), teacher(),
            Map.of("expectedVersion", version, "items", Arrays.asList(items)));
    }

    private void confirm(long classId) {
        scenario.call("POST", scenario.sheetPath(courseId, classId) + "/confirm", teacher(),
            Map.of("expectedVersion", latestVersion(classId)));
    }

    private GradeInput item(String number, Number score) {
        return new GradeInput(scenario.studentId(number), score);
    }

    private GradeInput[] currentItems(long classId) {
        return scores(classId).entrySet().stream().map(entry -> item(entry.getKey(), entry.getValue()))
            .toArray(GradeInput[]::new);
    }

    private long sheetId(long classId) {
        return scenario.jdbc().queryForObject(
            "SELECT id FROM grade_sheet WHERE course_id = ? AND class_group_id = ?", Long.class, courseId, classId);
    }

    private int latestVersion(long classId) {
        return scenario.jdbc().queryForObject("SELECT version FROM grade_sheet WHERE id = ?", Integer.class, sheetId(classId));
    }

    private String sheetStatus(long classId) {
        return scenario.jdbc().queryForObject("SELECT status FROM grade_sheet WHERE id = ?", String.class, sheetId(classId));
    }

    private LocalDateTime confirmedTime(long classId) {
        return scenario.jdbc().queryForObject(
            "SELECT confirmed_at FROM grade_sheet WHERE id = ?", LocalDateTime.class, sheetId(classId));
    }

    private Map<String, Integer> scores(long classId) {
        return scenario.jdbc().query("""
            SELECT s.student_no, g.score
            FROM enrollment e JOIN student s ON s.id = e.student_id
            LEFT JOIN grade g ON g.student_id = s.id AND g.sheet_id = ?
            WHERE e.course_id = ? AND e.group_class_id = ? AND e.status = 'ACTIVE'
            ORDER BY s.student_no
            """, rs -> {
                Map<String, Integer> result = new LinkedHashMap<>();
                while (rs.next()) result.put(rs.getString(1), rs.getObject(2, Integer.class));
                return result;
            }, sheetId(classId), courseId, classId);
    }

    private JsonNode responseRow(String studentNo) {
        return byStudentNo(scenario.result().path("rows"), studentNo);
    }

    private JsonNode issue(String studentNo) {
        return byStudentNo(scenario.result().path("details"), studentNo);
    }

    private static JsonNode byStudentNo(JsonNode array, String studentNo) {
        return elements(array).stream().filter(node -> studentNo.equals(node.path("studentNo").asText())).findFirst()
            .orElseThrow(() -> new AssertionError("响应中缺少学号 " + studentNo));
    }

    private static List<JsonNode> elements(JsonNode node) {
        assertThat(node.isArray()).isTrue();
        return StreamSupport.stream(node.spliterator(), false).toList();
    }

    public record GradeInput(long studentId, Number score) {}
}
