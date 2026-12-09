package edu.grades.acceptance.roster;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** 班级与学生管理的验收步骤。场景准备数据在场景事务结束时回滚。 */
public class RosterSteps {
    private final AcceptanceCase scenario;
    private int initialClassCount;
    private long selectedClass;
    private long selectedCourse;
    private long selectedStudent;
    private String selectedStudentNo;
    private String initialPassword;
    private List<String> backgroundStudentNos;
    private JsonNode beforeSheet;
    private List<Map<String, Object>> beforeClasses;
    private List<Map<String, Object>> beforeStudents;

    public RosterSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Given("班级 {string} 内有 {int} 名学生：{string} 至 {string}")
    public void seededClass(String name, int count, String first, String last) {
        selectedClass = scenario.classId(name);
        backgroundStudentNos = studentNosOf(selectedClass);
        assertThat(backgroundStudentNos).hasSize(count).startsWith(first).endsWith(last);
        initialClassCount = scenario.jdbc().queryForObject("SELECT COUNT(*) FROM class_group", Integer.class);
    }

    @When("王老师新建班级 {string}")
    @When("王老师再次新建班级 {string}")
    @When("王老师提交名称为 {string} 的新建班级请求")
    public void createClass(String name) {
        var response = call("POST", "/api/classes", Map.of("name", name));
        if (scenario.status() == 201) {
            selectedClass = response.path("id").asLong();
        }
    }

    @Then("班级列表中出现 {string}")
    public void appearsInDirectory(String name) {
        var found = listClasses().stream().filter(item -> item.path("name").asText().equals(name)).toList();
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("id").asLong()).isEqualTo(selectedClass);
    }

    @Then("该班学生人数为 {int}")
    @Then("该班学生人数仍为 {int}")
    @Then("该班人数仍为 {int}")
    public void classHasStudentCount(int count) {
        var group = listClasses().stream().filter(item -> item.path("id").asLong() == selectedClass)
            .findFirst().orElseThrow();
        assertThat(group.path("studentCount").asInt(-1)).isEqualTo(count);
    }

    @Then("班级列表中 {string} 只有一条")
    public void uniqueActiveClass(String name) {
        assertThat(listClasses()).filteredOn(item -> item.path("name").asText().equals(name)).hasSize(1);
    }

    @Then("未产生任何班级记录")
    public void classCountUnchanged() {
        assertThat(scenario.jdbc().queryForObject("SELECT COUNT(*) FROM class_group", Integer.class))
            .isEqualTo(initialClassCount);
    }

    @Given("{string} 已录入 {int} 条草稿成绩")
    public void captureDraftScores(String name, int scored) {
        selectedClass = scenario.classId(name);
        selectedCourse = scenario.courseId("CS201");
        beforeSheet = sheet(selectedCourse, selectedClass);
        assertThat(beforeSheet.path("status").asText()).isEqualTo("DRAFT");
        assertThat(items(beforeSheet.path("rows"))).filteredOn(row -> row.path("score").isIntegralNumber()).hasSize(scored);
    }

    @When("王老师把该班改名为 {string}")
    public void renameClass(String name) {
        var response = call("PATCH", classPath(), Map.of("name", name));
        if (scenario.status() == 200) {
            assertThat(response.path("name").asText()).isEqualTo(name);
        }
    }

    @When("王老师把 {string} 改名为已被占用的 {string}")
    public void renameWithExistingName(String currentName, String existingName) {
        selectedClass = scenario.classId(currentName);
        assertThat(scenario.classId(existingName)).isNotEqualTo(selectedClass);
        renameClass(existingName);
    }

    @Then("{int} 条草稿成绩的分数与归属班级保持不变")
    public void draftScoresUnchanged(int count) {
        var after = sheet(selectedCourse, selectedClass);
        assertThat(after.path("classId").asLong()).isEqualTo(selectedClass);
        assertThat(after.path("status").asText()).isEqualTo("DRAFT");
        assertThat(items(after.path("rows"))).filteredOn(row -> row.path("score").isIntegralNumber()).hasSize(count);
        assertThat(after.path("rows")).isEqualTo(beforeSheet.path("rows"));
    }

    @Then("原名称仍为 {string}")
    public void originalClassNameUnchanged(String name) {
        assertThat(scenario.classId(name)).isEqualTo(selectedClass);
    }

    @When("王老师在 {string} 添加学生 学号 {string}、姓名 {string}")
    public void addStudent(String className, String studentNo, String name) {
        selectedClass = scenario.classId(className);
        addToSelectedClass(studentNo, name);
    }

    @When("王老师在 {string} 添加学号 {string}（已属 2402 班）")
    public void addStudentFromAnotherClass(String className, String studentNo) {
        assertThat(studentNosOf(scenario.classId("软件工程 2402 班"))).contains(studentNo);
        addStudent(className, studentNo, "重复学号");
    }

    @When("王老师提交 学号 {string}、姓名 {string} 的新增学生请求")
    public void addToSelectedClass(String studentNo, String name) {
        selectedStudentNo = studentNo;
        var response = call("POST", classPath() + "/students", Map.of("studentNo", studentNo, "name", name));
        if (scenario.status() == 201) {
            initialPassword = response.path("account").path("initialPassword").asText();
            assertThat(response.path("account").path("username").asText()).isEqualTo(studentNo);
        }
    }

    @When("王老师再次添加 学号 {string}、姓名 {string} 到 {string}")
    public void addDuplicateStudent(String studentNo, String name, String className) {
        addStudent(className, studentNo, name);
    }

    @Then("返回的初始密码为 {string}")
    public void passwordIs(String expected) {
        assertThat(initialPassword).isEqualTo(expected);
    }

    @Then("该班人数由 {int} 变为 {int}")
    public void studentCountIncreased(int before, int after) {
        assertThat(backgroundStudentNos).hasSize(before);
        classHasStudentCount(after);
    }

    @When("用 {string} 与初始密码登录")
    public void loginWithInitialPassword(String username) {
        assertThat(initialPassword).isNotBlank();
        scenario.login(username, initialPassword);
    }

    @Then("登录成功且角色为 {string}")
    public void createdStudentCanLogIn(String role) {
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(scenario.result().path("role").asText()).isEqualTo(role);
        assertThat(scenario.result().path("username").asText()).isEqualTo(selectedStudentNo);
    }

    @Then("提示信息中包含该学号当前所在班级 {string}")
    public void duplicateMessageContainsClass(String className) {
        assertThat(scenario.result().path("message").asText()).contains(className);
        assertThat(scenario.result().path("details").get(0).path("className").asText()).isEqualTo(className);
    }

    @Then("未建立重复账号")
    public void oneAccountExists() {
        Integer count = scenario.jdbc().queryForObject("SELECT COUNT(*) FROM app_user WHERE username = ?",
            Integer.class, selectedStudentNo);
        assertThat(count).isEqualTo(1);
    }

    @Then("{string} 的班级归属仍为 2402 班")
    public void classAffiliationUnchanged(String studentNo) {
        assertThat(studentNosOf(scenario.classId("软件工程 2402 班"))).contains(studentNo);
        assertThat(studentNosOf(selectedClass)).doesNotContain(studentNo);
    }

    @Then("错误详情中的字段名为 {string}")
    public void showsInvalidField(String field) {
        assertThat(items(scenario.result().path("details")))
            .extracting(item -> item.path("field").asText()).contains(field);
    }

    @Then("该学号只有一条学生档案")
    public void uniqueStudentProfile() {
        Integer count = scenario.jdbc().queryForObject("SELECT COUNT(*) FROM student WHERE student_no = ?",
            Integer.class, selectedStudentNo);
        assertThat(count).isEqualTo(1);
    }

    @Given("王老师新建了空班级 {string}")
    public void createEmptyClassForDeletion(String name) {
        beforeClasses = activeClasses();
        beforeStudents = allStudents();
        createClass(name);
        assertThat(scenario.status()).isEqualTo(201);
        assertThat(scenario.result().path("studentCount").asInt(-1)).isZero();
    }

    @When("王老师删除该班")
    public void deleteClass() {
        call("DELETE", classPath(), null);
    }

    @Then("班级列表中不再出现 {string}")
    public void removedFromDirectory(String name) {
        assertThat(listClasses()).noneMatch(group -> group.path("name").asText().equals(name));
    }

    @Then("其他班级与学生记录不受影响")
    public void otherRowsUnchanged() {
        assertThat(activeClasses()).isEqualTo(beforeClasses);
        assertThat(allStudents()).isEqualTo(beforeStudents);
    }

    @When("王老师删除仍有 {int} 名学生的 {string}")
    public void deletePopulatedClass(int count, String name) {
        selectedClass = scenario.classId(name);
        assertThat(studentNosOf(selectedClass)).hasSize(count);
        // 非空班保护独立于 E02 中 CS203 已确认的开发样例。
        scenario.clearPublishedForClass(selectedClass);
        beforeClasses = activeClasses();
        beforeStudents = allStudents();
        deleteClass();
    }

    @Then("提示信息中包含学生人数 {int}")
    public void deletionErrorShowsCount(int count) {
        assertThat(scenario.result().path("message").asText()).contains(count + " 名学生");
        assertThat(scenario.result().path("details").get(0).path("value").asInt(-1)).isEqualTo(count);
    }

    @Then("该班与 {int} 名学生记录均不变")
    public void populatedClassUnchanged(int count) {
        assertThat(studentNosOf(selectedClass)).hasSize(count);
        otherRowsUnchanged();
    }

    @Given("{string} 在 {string} 中的成绩已最终确认")
    public void confirmClassForDeletion(String name, String code) {
        selectedClass = scenario.classId(name);
        selectedCourse = scenario.courseId(code);
        completeDraftScores();
        var draft = sheet(selectedCourse, selectedClass);
        call("POST", sheetPath() + "/confirm", Map.of("expectedVersion", draft.path("version").asInt()));
        assertThat(scenario.status()).isEqualTo(200);
        beforeSheet = sheet(selectedCourse, selectedClass);
        assertThat(beforeSheet.path("status").asText()).isEqualTo("CONFIRMED");
    }

    @Then("该班成绩仍可查询")
    public void confirmedScoresStillQueryable() {
        var current = sheet(selectedCourse, selectedClass);
        assertThat(current.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(current.path("rows")).isEqualTo(beforeSheet.path("rows"));
    }

    @Given("{string} 的 {int} 名学生已全部转出到其他班级")
    public void transferAllStudentsOut(String name, int count) {
        selectedClass = scenario.classId(name);
        assertThat(studentNosOf(selectedClass)).hasSize(count).isEqualTo(backgroundStudentNos);
        scenario.clearPublishedForClass(selectedClass);
        long target = scenario.classId("软件工程 2402 班");
        for (String studentNo : backgroundStudentNos) {
            transfer(scenario.studentId(studentNo), target);
            assertThat(scenario.status()).isEqualTo(200);
        }
        assertThat(studentNosOf(selectedClass)).isEmpty();
    }

    @Given("该班在 {string} 的历史成绩仍存在")
    public void captureHistoricalScores(String code) {
        selectedCourse = scenario.courseId(code);
        completeDraftScores();
        beforeSheet = sheet(selectedCourse, selectedClass);
        assertThat(items(beforeSheet.path("rows"))).hasSize(backgroundStudentNos.size())
            .allMatch(row -> row.path("score").isIntegralNumber());
    }

    @Then("这 {int} 名学生的档案仍然存在")
    public void studentsRemainAfterClassDeletion(int count) {
        assertThat(backgroundStudentNos).hasSize(count).allMatch(number -> scenario.studentId(number) > 0);
    }

    @Then("这 {int} 名学生在 {string} 的历史成绩仍可查询")
    public void historicalScoresStillQueryable(int count, String code) {
        var rows = sheet(scenario.courseId(code), selectedClass).path("rows");
        assertThat(rows.size()).isEqualTo(count);
        assertThat(rows).isEqualTo(beforeSheet.path("rows"));
    }

    @Given("张一 {string} 属于 {string}")
    public void identifyStudent(String studentNo, String name) {
        selectedStudentNo = studentNo;
        selectedStudent = scenario.studentId(studentNo);
        assertThat(studentNosOf(scenario.classId(name))).contains(studentNo);
    }

    @Given("张一已加入 {string}，分组为 {string}，草稿成绩为 {int}")
    public void ensureStudentDraft(String code, String name, int score) {
        var sheet = sheet(scenario.courseId(code), scenario.classId(name));
        assertThat(sheet.path("status").asText()).isEqualTo("DRAFT");
        assertThat(rowForStudent(sheet).path("score").asInt(-1)).isEqualTo(score);
    }

    @When("王老师把张一的当前班级改为 {string}")
    public void transferStudent(String destination) {
        transfer(selectedStudent, scenario.classId(destination));
    }

    @Then("张一的当前班级为 {string}")
    public void studentCurrentGroup(String name) {
        assertThat(scenario.result().path("className").asText()).isEqualTo(name);
        assertThat(studentNosOf(scenario.classId(name))).contains(selectedStudentNo);
    }

    @Then("打开 {string} 的 {string} 成绩册，张一仍在名单中且分数为 {int}")
    public void originalGroupStillShowsScore(String code, String name, int score) {
        var sheet = sheet(scenario.courseId(code), scenario.classId(name));
        assertThat(rowForStudent(sheet).path("score").asInt(-1)).isEqualTo(score);
    }

    @Then("打开 {string} 的 {string} 成绩册，名单中不出现张一")
    public void newGroupExcludesHistoricalMembership(String code, String name) {
        var sheet = sheet(scenario.courseId(code), scenario.classId(name));
        assertThat(items(sheet.path("rows"))).noneMatch(row -> row.path("studentId").asLong() == selectedStudent);
    }

    @When("王老师把 {string} 的学号改为 {string}")
    public void useExistingStudentNumber(String original, String duplicate) {
        selectedStudent = scenario.studentId(original);
        call("PATCH", "/api/students/" + selectedStudent, Map.of("studentNo", duplicate));
    }

    @Then("原学号 {string} 保持不变")
    public void originalStudentNumberUnchanged(String number) {
        assertThat(scenario.studentId(number)).isEqualTo(selectedStudent);
    }

    @When("王老师按学号 {string} 查询学生")
    public void searchNumber(String studentNo) {
        call("GET", "/api/students?keyword=" + URLEncoder.encode(studentNo, StandardCharsets.UTF_8), null);
    }

    @Then("返回列表为空且 total 为 {int}")
    public void emptySearchResults(int total) {
        assertThat(scenario.result().path("total").asInt(-1)).isEqualTo(total);
        assertThat(scenario.result().path("items").isArray()).isTrue();
        assertThat(scenario.result().path("items").size()).isZero();
    }

    @Then("响应中不出现任何其他学生的学号或姓名")
    public void noOtherStudentData() {
        var privateValues = allStudents().stream().flatMap(row -> List.of(row.get("student_no"), row.get("name")).stream())
            .map(Object::toString).toList();
        String response = scenario.result().toString();
        assertThat(privateValues).noneMatch(response::contains);
    }

    private JsonNode call(String method, String path, Object payload) {
        return scenario.call(method, path, scenario.teacher(), payload);
    }

    private String classPath() {
        return "/api/classes/" + selectedClass;
    }

    private String sheetPath() {
        return scenario.sheetPath(selectedCourse, selectedClass);
    }

    private List<JsonNode> listClasses() {
        var response = call("GET", "/api/classes", null);
        assertThat(scenario.status()).isEqualTo(200);
        return items(response);
    }

    private JsonNode sheet(long courseId, long classId) {
        var response = call("GET", scenario.sheetPath(courseId, classId), null);
        assertThat(scenario.status()).isEqualTo(200);
        return response;
    }

    private void transfer(long studentId, long classId) {
        call("PATCH", "/api/students/" + studentId, Map.of("classId", classId));
    }

    private List<String> studentNosOf(long classId) {
        return scenario.jdbc().queryForList(
            "SELECT student_no FROM student WHERE current_class_id = ? ORDER BY student_no", String.class, classId);
    }

    private List<Map<String, Object>> allStudents() {
        return scenario.jdbc().queryForList("SELECT id, student_no, name, current_class_id FROM student ORDER BY id");
    }

    private List<Map<String, Object>> activeClasses() {
        return scenario.jdbc().queryForList("SELECT id, name FROM class_group WHERE deleted_at IS NULL ORDER BY id");
    }

    private static List<JsonNode> items(JsonNode array) {
        assertThat(array.isArray()).isTrue();
        return StreamSupport.stream(array.spliterator(), false).toList();
    }

    private JsonNode rowForStudent(JsonNode sheet) {
        return items(sheet.path("rows")).stream()
            .filter(row -> row.path("studentId").asLong() == selectedStudent).findFirst().orElseThrow();
    }

    private void completeDraftScores() {
        var draft = sheet(selectedCourse, selectedClass);
        assertThat(draft.path("status").asText()).isEqualTo("DRAFT");
        List<Map<String, Number>> remaining = new ArrayList<>();
        for (JsonNode row : draft.path("rows")) {
            if (row.path("score").isNull()) {
                remaining.add(Map.of("studentId", row.path("studentId").asLong(), "score", 75));
            }
        }
        if (!remaining.isEmpty()) {
            call("PUT", sheetPath(), Map.of("expectedVersion", draft.path("version").asInt(), "items", remaining));
            assertThat(scenario.status()).isEqualTo(200);
        }
    }
}
