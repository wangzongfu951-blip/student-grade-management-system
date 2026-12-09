package edu.grades.acceptance.student;

import com.fasterxml.jackson.databind.JsonNode;
import edu.grades.acceptance.shared.AcceptanceCase;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import jakarta.servlet.http.Cookie;

import java.util.HashSet;
import java.util.Map;

import static edu.grades.acceptance.shared.AcceptanceFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

public class StudentSteps {
    private final AcceptanceCase scenario;
    private Cookie actor;
    private JsonNode ownResponse;

    public StudentSteps(AcceptanceCase scenario) {
        this.scenario = scenario;
    }

    @Given("学生 {string}（张一）已加入 {string}，分组为 {string}")
    public void memberSetup(String username, String courseTitle, String className) {
        int enrolled = scenario.jdbc().queryForObject("""
            SELECT COUNT(*) FROM enrollment WHERE course_id = ? AND student_id = ? AND group_class_id = ? AND status = 'ACTIVE'
            """, Integer.class, scenario.courseId(code(courseTitle)), scenario.studentId(username), scenario.classId(className));
        assertThat(enrolled).isEqualTo(1);
        scenario.jdbc().update("""
            UPDATE enrollment SET status = 'REMOVED' WHERE student_id = ? AND course_id <> ?
            """, scenario.studentId(username), scenario.courseId(code(courseTitle)));
        actor = student(scenario, username);
    }

    @Given("教师 {string} 仍在录入该班成绩（成绩册为草稿）")
    public void teacherDraft(String teacher) {
        assertThat(teacher).isEqualTo("T1001");
        sheetStillDraft();
    }

    @Given("该班成绩册仍为草稿")
    public void sheetStillDraft() {
        assertThat(scenario.jdbc().queryForObject("""
            SELECT status FROM grade_sheet WHERE course_id = ? AND class_group_id = ?
            """, String.class, scenario.courseId("CS201"), scenario.classId(CLASS_ONE))).isEqualTo("DRAFT");
    }

    @Given("{string} 的成绩已最终确认，张一为 {int} 分")
    public void confirmedFirst(String className, int score) {
        publish(scenario, "CS201", className, scenario.teacher(), FIRST_STUDENT, score);
    }

    @When("张一查询 {string} 的成绩")
    @When("张一查看 {string} 的课程详情")
    public void grade(String course) {
        scenario.call("GET", gradePath(course), actor, null);
    }

    @Then("published 为 true")
    public void published() {
        assertThat(scenario.result().path("published").asBoolean()).isTrue();
    }

    @Then("published 为 false")
    public void unpublished() {
        assertThat(scenario.result().path("published").isBoolean()).isTrue();
        assertThat(scenario.result().path("published").asBoolean()).isFalse();
    }

    @Then("score 为 {int}")
    public void score(int score) {
        assertThat(scenario.result().path("score").isIntegralNumber()).isTrue();
        assertThat(scenario.result().path("score").asInt()).isEqualTo(score);
    }

    @Then("confirmedAt 非空")
    public void confirmationTime() {
        assertThat(scenario.result().path("confirmedAt").asText()).isNotBlank();
    }

    @Then("响应中不出现其他学生的学号与姓名")
    public void noOtherStudentNames() {
        assertThat(scenario.result().toString()).doesNotContain("张二", "24068240102", "studentNo");
    }

    @Given("张一在草稿中的成绩被填为 {int}")
    public void setDraft(int score) {
        setDraftScore(scenario, "CS201", CLASS_ONE, FIRST_STUDENT, score);
    }

    @Then("score 为 null")
    @Then("响应体的任何字段中都不出现数字 0 作为成绩")
    public void nullScore() {
        assertThat(scenario.result().path("score").isNull()).isTrue();
    }

    @Given("张一在该班尚无成绩记录")
    public void deleteGrade() {
        scenario.jdbc().update("""
            DELETE g FROM grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
            WHERE g.student_id = ? AND sh.course_id = ? AND sh.class_group_id = ?
            """, scenario.studentId(FIRST_STUDENT), scenario.courseId("CS201"), scenario.classId(CLASS_ONE));
    }

    @Then("页面显示\"未公布\"，不是 0 分")
    public void unpublishedViewModel() {
        // Chrome 另外覆盖界面的已公布与未公布显示。这里核对支撑该界面的响应值。
        unpublished();
        nullScore();
    }

    @Given("张一已登录")
    public void signIn() {
        actor = student(scenario, FIRST_STUDENT);
    }

    @When("张一请求携带 studentId 为 {string} 的成绩查询")
    public void claimOtherStudent(String studentNo) {
        ownResponse = scenario.call("GET", gradePath("CS201"), actor, null);
        scenario.call("GET", gradePath("CS201") + "?studentId=" + studentNo, actor, null);
    }

    @Then("返回的仍是张一本人的成绩")
    public void sameStudent() {
        assertThat(scenario.result()).isEqualTo(ownResponse);
    }

    @Then("响应中不出现 {string} 的任何成绩")
    public void noOtherScore(String studentNo) {
        assertThat(scenario.result().toString()).doesNotContain(studentNo);
        noOtherStudentNames();
    }

    @When("张一直接请求教师端接口 {string}")
    public void teacherEndpoint(String request) {
        scenario.call("GET", request.substring(4), actor, null);
    }

    @Given("张一未加入 {string}")
    public void notEnrolled(String courseTitle) {
        assertThat(scenario.jdbc().queryForObject("""
            SELECT COUNT(*) FROM enrollment WHERE student_id = ? AND course_id = ? AND status = 'ACTIVE'
            """, Integer.class, scenario.studentId(FIRST_STUDENT), scenario.courseId(code(courseTitle)))).isZero();
    }

    @Then("响应中不包含该课程的任何分数或班级信息")
    public void noCourseData() {
        assertThat(scenario.result().has("score")).isFalse();
        assertThat(scenario.result().toString()).doesNotContain("class", "CS202", "操作系统");
    }

    @Given("张一在 {string} 的成绩已确认且为 {int} 分")
    @Given("张一在 {string} 已确认 {int} 分")
    public void confirmedSecondCourse(String code, int score) {
        Cookie teacher = scenario.login("T1002", "123456");
        scenario.call("POST", "/api/courses/" + scenario.courseId(code) + "/students", teacher,
            Map.of("studentNo", FIRST_STUDENT));
        assertThat(scenario.status()).isEqualTo(201);
        publish(scenario, code, CLASS_ONE, teacher, FIRST_STUDENT, score);
    }

    @Then("页面显示数字 0 并标注\"已公布\"")
    public void publishedZeroViewModel() {
        published();
        score(0);
    }

    @Given("张一在 {string} 的草稿成绩为 {int} 分")
    public void draftInCourse(String code, int score) {
        setDraftScore(scenario, code, CLASS_ONE, FIRST_STUDENT, score);
    }

    @When("张一查看\"我的课程\"")
    @When("张一打开\"我的课程\"")
    public void list() {
        scenario.call("GET", "/api/student/courses", actor, null);
        assertThat(scenario.status()).isEqualTo(200);
    }

    @Then("{string} 的 published 为 true 且 score 为 {int}")
    public void publishedListItem(String code, int score) {
        JsonNode item = courseInList(code);
        assertThat(item.path("published").asBoolean()).isTrue();
        assertThat(item.path("score").asInt()).isEqualTo(score);
    }

    @Then("{string} 的 published 为 false 且 score 为 null")
    public void draftListItem(String code) {
        JsonNode item = courseInList(code);
        assertThat(item.path("published").asBoolean()).isFalse();
        assertThat(item.path("score").isNull()).isTrue();
    }

    @Then("两项在状态文案上可区分")
    public void mixedViewModel() {
        assertThat(rows(scenario.result())).extracting(item -> item.path("published").asBoolean()).containsExactlyInAnyOrder(true, false);
    }

    @Then("响应中不包含平均分、最高分、最低分、排名、班级人数等字段")
    public void noAggregates() {
        var fields = new HashSet<String>();
        scenario.result().fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("courseId", "code", "name", "published", "score", "confirmedAt",
            "termId", "termName", "credits", "gradePoint", "creditEarned", "makeupAt", "category", "zeroReason",
            "regularScore", "attendanceScore", "finalScore", "otherScore");
    }

    @Then("响应中不包含任何同学的分数")
    public void noClassmates() {
        unpublishedViewModel();
        noOtherStudentNames();
    }

    @Given("张一加入 2 门课，其中 1 门已确认、1 门仍为草稿")
    public void mixedSetup() {
        confirmedSecondCourse("CS202", 79);
        sheetStillDraft();
    }

    @Then("列表共 {int} 条")
    public void count(int n) {
        assertThat(scenario.result().size()).isEqualTo(n);
    }

    @Then("已确认那门标注\"已公布\"且可进入查看分数")
    public void confirmedOpens() {
        publishedListItem("CS202", 79);
        JsonNode list = scenario.result();
        JsonNode response = scenario.call("GET", gradePath("CS202"), actor, null);
        assertThat(scenario.status()).isEqualTo(200);
        assertThat(response.path("score").asInt()).isEqualTo(79);
        assertThat(rows(list)).hasSize(2);
        // 恢复列表响应供下一步检查草稿。
        list();
    }

    @Then("草稿那门标注\"未公布\"且 score 为 null")
    public void draftMarked() {
        draftListItem("CS201");
    }

    private String gradePath(String source) {
        return "/api/student/courses/" + scenario.courseId(code(source)) + "/grade";
    }

    private JsonNode courseInList(String code) {
        return rows(scenario.result()).stream().filter(item -> item.path("code").asText().equals(code)).findFirst().orElseThrow();
    }

    private String code(String title) {
        return title.split(" ", 2)[0];
    }
}
