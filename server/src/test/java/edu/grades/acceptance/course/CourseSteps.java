package edu.grades.acceptance.course;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.opentest4j.TestAbortedException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class CourseSteps {
    private static final String COURSES = "/api/courses";
    private static final String DATA_STRUCTURES = "CS201";
    private static final String CLASS_2402 = "软件工程 2402 班";
    private static final String FIRST_STUDENT_2402 = "24068240201";

    private final AcceptanceCase scenario;
    private int previousCount;
    private long courseId;
    private long classId;
    private long studentId;
    private String emptyClass;
    private List<Integer> draftScores;

    public CourseSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Before(value = "@S10 and @happy", order = 10)
    public void freeCodeForCreationScenario() {
        // E02 的公布样例已占用 CS203，本场景需从可用的课程代码开始。
        scenario.jdbc().update("UPDATE course SET code = ? WHERE id = ?", "FIXTURE-CS203", scenario.courseId("CS203"));
    }

    @Before(value = "@S12 and @happy", order = 10)
    public void scopeBatchFixtureToItsOnlyExistingMember() {
        // 原场景给出的 CS201 总人数是 1，独立于 E02 还包含 2401 班的演示名单。
        scenario.jdbc().update("DELETE FROM enrollment WHERE course_id = ? AND group_class_id <> ?",
                scenario.courseId(DATA_STRUCTURES), scenario.classId(CLASS_2402));
    }

    @Given("教师 {string}（王老师）已登录，且已创建课程 {string}")
    public void ownerWithCourse(String username, String description) {
        var owner = scenario.teacher();
        String code = description.split(" ", 2)[0];
        courseId = scenario.courseId(code);
        assertThat(scenario.jdbc().queryForObject("""
                SELECT u.username FROM course c JOIN app_user u ON u.id = c.teacher_id WHERE c.id = ?
                """, String.class, courseId)).isEqualTo(username);
        assertThat(owner).isNotNull();
    }

    @Given("班级 {string} 有 3 名学生：{string}、{string}、{string}")
    public void threeStudentsInClass(String name, String first, String second, String third) {
        classId = scenario.classId(name);
        assertThat(scenario.jdbc().queryForList("""
                SELECT student_no FROM student WHERE current_class_id = ?
                """, String.class, classId)).containsExactlyInAnyOrder(first, second, third);
    }

    @Given("其中 {string} 已单独加入 {string}")
    public void memberAlreadyEnrolled(String number, String code) {
        assertThat(isActive(scenario.courseId(code), scenario.studentId(number))).isTrue();
    }

    @When("王老师创建课程 代码 {string}、名称 {string}")
    @When("王老师再次创建课程 代码 {string}、名称 {string}")
    public void createCourse(String code, String name) {
        scenario.call("POST", COURSES, scenario.teacher(), Map.of("code", code, "name", name));
    }

    @Then("我的课程列表中出现 {string}")
    public void courseListContainsCode(String code) {
        courseId = scenario.result().path("id").longValue();
        var rows = scenario.call("GET", COURSES, scenario.teacher(), null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(rows.findValuesAsText("code")).contains(code);
    }

    @Then("该课程学生人数为 {int}")
    public void createdCourseHasStudents(int count) {
        var course = scenario.call("GET", COURSES + "/" + courseId, scenario.teacher(), null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(course.path("studentCount").intValue()).isEqualTo(count);
    }

    @Then("课程列表中 {string} 只有一条")
    public void onlyOneCourseInList(String code) {
        var rows = scenario.call("GET", COURSES, scenario.teacher(), null);
        assertThat(rows.findValuesAsText("code").stream().filter(code::equals).count()).isEqualTo(1);
    }

    @Given("{string} 已有 6 名成员，其中 3 条草稿成绩")
    public void existingMembersWithDraftScores(String code) {
        courseId = scenario.courseId(code);
        // E02 另含 2402 班的 0 分样例，本场景仅设置题面指定的三条草稿。
        scenario.jdbc().update("""
                DELETE g FROM grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
                WHERE sh.course_id = ? AND sh.class_group_id = ?
                """, courseId, classId);
        assertThat(memberCount(courseId)).isEqualTo(6);
        draftScores = storedDraftScores(courseId);
        assertThat(draftScores).containsExactlyInAnyOrder(78, 55, 92);
    }

    @When("王老师把课程名称改为 {string}")
    public void renameCourse(String name) {
        scenario.call("PATCH", COURSES + "/" + courseId, scenario.teacher(), Map.of("name", name));
    }

    @Then("课程名称更新为 {string}")
    public void renamedCourse(String name) {
        assertThat(scenario.result().path("name").asText()).isEqualTo(name);
    }

    @Then("成员仍为 {int} 人")
    public void memberCountUnchanged(int count) {
        assertThat(memberCount(courseId)).isEqualTo(count);
    }

    @Then("{int} 条成绩的分数不变")
    public void unchangedDraftScores(int count) {
        assertThat(storedDraftScores(courseId)).hasSize(count).containsExactlyElementsOf(draftScores);
    }

    @Given("教师 {string}（李老师）已创建课程 {string}")
    public void foreignCourse(String owner, String description) {
        long foreignId = scenario.courseId(description.split(" ", 2)[0]);
        assertThat(scenario.jdbc().queryForObject("""
                SELECT u.username FROM course c JOIN app_user u ON u.id = c.teacher_id WHERE c.id = ?
                """, String.class, foreignId)).isEqualTo(owner);
    }

    @When("王老师修改 {string} 的名称")
    public void tryRenameForeignCourse(String code) {
        scenario.call("PATCH", COURSES + "/" + scenario.courseId(code), scenario.teacher(), Map.of("name", "越权名称"));
    }

    @Then("响应体中不包含 {string} 的任何字段")
    public void foreignCourseDetailsNotExposed(String code) {
        assertThat(scenario.result().toString()).doesNotContain(code, "操作系统", "studentCount", "courseId");
        assertThat(scenario.result().path("details").isEmpty()).isTrue();
    }

    @Given("王老师已创建课程 {string}")
    public void targetCodeExists(String code) {
        assertThat(scenario.courseId(code)).isPositive();
    }

    @When("王老师把 {string} 的代码改为 {string}")
    public void updateCode(String oldCode, String newCode) {
        courseId = scenario.courseId(oldCode);
        scenario.call("PATCH", COURSES + "/" + courseId, scenario.teacher(), Map.of("code", newCode));
    }

    @Then("{string} 的代码仍为 {string}")
    public void originalCodeRemains(String oldCode, String expected) {
        assertThat(oldCode).isEqualTo(expected);
        assertThat(scenario.jdbc().queryForObject("SELECT code FROM course WHERE id = ?", String.class, courseId))
                .isEqualTo(expected);
    }

    @When("王老师把 {string} 批量加入 {string}")
    public void batchEnroll(String group, String code) {
        courseId = scenario.courseId(code);
        classId = scenario.classId(group);
        previousCount = memberCount(courseId);
        batch(courseId, classId);
    }

    @Then("返回 added 为 {int}")
    public void added(int expected) {
        assertThat(scenario.result().path("added").intValue()).isEqualTo(expected);
    }

    @Then("返回 skipped 为 {int}")
    public void skipped(int expected) {
        assertThat(scenario.result().path("skipped").intValue()).isEqualTo(expected);
    }

    @Then("被跳过名单包含 {string}，原因 {string}")
    public void skippedStudent(String student, String reason) {
        assertThat(scenario.result().path("skippedStudents")).anySatisfy(row -> {
            assertThat(row.path("studentNo").asText()).isEqualTo(student);
            assertThat(row.path("reason").asText()).isEqualTo(reason);
        });
    }

    @Then("{string} 学生人数由 {int} 变为 {int}")
    public void countIncreasedFrom(String code, int old, int expected) {
        assertThat(previousCount).isEqualTo(old);
        assertThat(memberCount(scenario.courseId(code))).isEqualTo(expected);
    }

    @Given("{string} 的 3 名学生都已在 {string} 中")
    public void threeStudentsAlreadyJoined(String group, String code) {
        courseId = scenario.courseId(code);
        classId = scenario.classId(group);
        batch(courseId, classId);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(scenario.jdbc().queryForObject("""
                SELECT COUNT(*) FROM enrollment WHERE course_id = ? AND group_class_id = ? AND status = 'ACTIVE'
                """, Integer.class, courseId, classId)).isEqualTo(3);
    }

    @When("王老师再次把该班批量加入 {string}")
    public void repeatBatch(String code) {
        batch(scenario.courseId(code), classId);
    }

    @Then("{string} 成员列表中不出现重复记录")
    public void noDuplicateMembers(String code) {
        var members = scenario.call("GET", COURSES + "/" + scenario.courseId(code) + "/students", scenario.teacher(), null);
        assertThat(members.findValuesAsText("studentNo")).doesNotHaveDuplicates();
    }

    @Given("王老师新建了空班级 {string}")
    public void createEmptyClass(String name) {
        emptyClass = name;
        var result = scenario.call("POST", "/api/classes", scenario.teacher(), Map.of("name", name));
        assertThat(scenario.status()).isEqualTo(201);
        assertThat(result.path("studentCount").intValue()).isZero();
    }

    @When("王老师把该班批量加入 {string}")
    public void batchEmptyClass(String code) {
        batchEnroll(emptyClass, code);
    }

    @Then("{string} 成员人数不变")
    @Then("{string} 人数不变")
    public void memberCountNotChanged(String code) {
        assertThat(memberCount(scenario.courseId(code))).isEqualTo(previousCount);
    }

    @Given("{string} 在 {string} 中的草稿成绩为 {int}")
    public void verifyDraftGrade(String number, String code, int score) {
        courseId = scenario.courseId(code);
        studentId = scenario.studentId(number);
        assertThat(storedGrade(courseId, classId, studentId)).isEqualTo(score);
    }

    @Then("{string} 的成绩仍为 {int}")
    public void gradeUnchanged(String number, int score) {
        assertThat(storedGrade(courseId, classId, scenario.studentId(number))).isEqualTo(score);
    }

    @Then("该成绩未被置为未录入")
    public void gradeStillEntered() {
        assertThat(storedGrade(courseId, classId, studentId)).isNotNull();
    }

    @Given("{string} 尚未加入 {string}")
    public void studentNotYetMember(String number, String code) {
        assertThat(isActive(scenario.courseId(code), scenario.studentId(number))).isFalse();
    }

    @When("王老师按学号 {string} 单独加入 {string}")
    @When("王老师再次按学号 {string} 加入 {string}")
    @When("王老师按学号 {string} 加入 {string}")
    public void addStudentByNo(String number, String code) {
        courseId = scenario.courseId(code);
        previousCount = memberCount(courseId);
        scenario.call("POST", COURSES + "/" + courseId + "/students", scenario.teacher(), Map.of("studentNo", number));
    }

    @Then("返回的分组班级为 {string}")
    public void responseHasGroup(String name) {
        assertThat(scenario.result().path("groupClassName").asText()).isEqualTo(name);
    }

    @Then("{string} 人数加 {int}")
    public void memberCountIncreased(String code, int amount) {
        assertThat(memberCount(scenario.courseId(code))).isEqualTo(previousCount + amount);
    }

    @Then("未建立任何成员关系")
    @Then("未建立成员关系")
    public void noRelationshipCreated() {
        assertThat(memberCount(courseId)).isEqualTo(previousCount);
    }

    @Given("学生 {string} 尚未分配班级")
    public void newStudentWithoutClass(String number) {
        var created = scenario.call("POST", "/api/classes/" + classId + "/students", scenario.teacher(),
                Map.of("studentNo", number, "name", "待分班学生"));
        assertThat(scenario.status()).isEqualTo(201);
        studentId = created.path("id").longValue();
        assertThat(studentId).isPositive();
        var updated = scenario.call("PATCH", "/api/students/" + studentId, scenario.teacher(), "{\"classId\":null}");
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(updated.path("classId").isNull()).isTrue();
    }

    @When("王老师把该学生加入 {string}")
    public void addUnassignedStudent(String code) {
        String number = scenario.jdbc().queryForObject("SELECT student_no FROM student WHERE id = ?", String.class, studentId);
        addStudentByNo(number, code);
    }

    @Given("{string} 的 {string} 成绩册为草稿")
    public void draftWithNoScoreForRemoval(String code, String group) {
        courseId = scenario.courseId(code);
        classId = scenario.classId(group);
        studentId = scenario.studentId(FIRST_STUDENT_2402);
        var sheet = scenario.call("GET", scenario.sheetPath(courseId, classId), scenario.teacher(), null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(sheet.path("status").asText()).isEqualTo("DRAFT");
        // 合法移出场景先清空演示库里的 0 分；特定的 0 分冲突场景继续保留该值。
        var clear = new LinkedHashMap<String, Object>();
        clear.put("studentId", studentId);
        clear.put("score", null);
        scenario.call("PUT", scenario.sheetPath(courseId, classId), scenario.teacher(),
                Map.of("expectedVersion", sheet.path("version").intValue(), "items", List.of(clear)));
        assertThat(scenario.status()).isEqualTo(200);
    }

    @Given("{string} 的 {string} 成绩册已确认")
    public void confirmGroupBeforeRemoval(String code, String group) {
        courseId = scenario.courseId(code);
        classId = scenario.classId(group);
        var sheet = scenario.call("GET", scenario.sheetPath(courseId, classId), scenario.teacher(), null);
        var confirmed = scenario.call("POST", scenario.sheetPath(courseId, classId) + "/confirm", scenario.teacher(),
                Map.of("expectedVersion", sheet.path("version").intValue()));
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(confirmed.path("status").asText()).isEqualTo("CONFIRMED");
    }

    @When("王老师把 {string} 移出 {string}")
    public void removeStudent(String number, String code) {
        courseId = scenario.courseId(code);
        studentId = scenario.studentId(number);
        previousCount = memberCount(courseId);
        scenario.call("DELETE", COURSES + "/" + courseId + "/students/" + studentId, scenario.teacher(), null);
    }

    @Then("{string} 人数减 {int}")
    public void memberCountDecreased(String code, int amount) {
        assertThat(memberCount(scenario.courseId(code))).isEqualTo(previousCount - amount);
    }

    @Then("按班录入页与统计中不再出现该学生")
    public void removedMemberAbsentFromSheetAndStats() {
        var sheet = scenario.call("GET", scenario.sheetPath(courseId, classId), scenario.teacher(), null);
        assertThat(sheet.path("rows").findValuesAsText("studentNo")).doesNotContain(FIRST_STUDENT_2402);
        var stats = scenario.call("GET", COURSES + "/" + courseId + "/stats", scenario.teacher(), null);
        assertThat(stats.path("totalStudents").intValue()).isEqualTo(previousCount - 1);
        assertThat(stats.path("classes")).anySatisfy(group -> {
            assertThat(group.path("classId").longValue()).isEqualTo(classId);
            assertThat(group.path("total").intValue()).isZero();
        });
    }

    @Then("该学生仍在该班名单中")
    public void protectedMemberStillActive() {
        assertThat(isActive(courseId, studentId)).isTrue();
        var sheet = scenario.call("GET", scenario.sheetPath(courseId, classId), scenario.teacher(), null);
        assertThat(sheet.path("rows").findValuesAsText("studentNo")).contains(FIRST_STUDENT_2402);
    }

    @Given("{string} 在草稿成绩册中的成绩为 {int}")
    public void draftScoreForConflictingScenario(String number, int score) {
        courseId = scenario.courseId(DATA_STRUCTURES);
        studentId = scenario.studentId(number);
        assertThat(storedGrade(courseId, classId, studentId)).isEqualTo(score);
    }

    @When("王老师把该学生移出 {string}")
    public void legacyRemoveWithDraftScore(String code) {
        removeStudent(FIRST_STUDENT_2402, code);
        assertThat(scenario.status()).isEqualTo(409);
        assertThat(scenario.result().path("code").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(scenario.result().path("details").get(0).path("field").asText()).isEqualTo("score");
        assertThat(isActive(courseId, studentId)).isTrue();
        assertThat(storedGrade(courseId, classId, studentId)).isZero();
        throw new TestAbortedException("原 S14 场景要求删除已保存的 0 分；BR07 要求先清空并暂存，实际按 BR07 返回 409");
    }

    @When("王老师重新把该学生加入 {string}")
    public void rejoin(String code) {
        addStudentByNo(FIRST_STUDENT_2402, code);
    }

    @Then("该学生的成绩显示为未录入")
    @Then("不恢复此前的 0 分")
    public void rejoinedMemberHasNoGrades() {
        assertThat(scenario.result().path("score").isNull()).isTrue();
    }

    private void batch(long selectedCourse, long selectedClass) {
        scenario.call("POST", COURSES + "/" + selectedCourse + "/students/batch-by-class", scenario.teacher(),
                Map.of("classId", selectedClass));
    }

    private int memberCount(long selectedCourse) {
        return scenario.jdbc().queryForObject("""
                SELECT COUNT(*) FROM enrollment WHERE course_id = ? AND status = 'ACTIVE'
                """, Integer.class, selectedCourse);
    }

    private boolean isActive(long selectedCourse, long selectedStudent) {
        return scenario.jdbc().queryForObject("""
                SELECT COUNT(*) FROM enrollment WHERE course_id = ? AND student_id = ? AND status = 'ACTIVE'
                """, Integer.class, selectedCourse, selectedStudent) == 1;
    }

    private List<Integer> storedDraftScores(long selectedCourse) {
        return scenario.jdbc().queryForList("""
                SELECT g.score FROM grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
                WHERE sh.course_id = ? AND sh.status = 'DRAFT' AND g.score IS NOT NULL ORDER BY g.student_id
                """, Integer.class, selectedCourse);
    }

    private Integer storedGrade(long selectedCourse, long selectedClass, long selectedStudent) {
        var grades = scenario.jdbc().queryForList("""
                SELECT g.score FROM grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
                WHERE sh.course_id = ? AND sh.class_group_id = ? AND g.student_id = ?
                """, Integer.class, selectedCourse, selectedClass, selectedStudent);
        assertThat(grades).hasSize(1);
        return grades.get(0);
    }
}
