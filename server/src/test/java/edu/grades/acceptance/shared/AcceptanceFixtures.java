package edu.grades.acceptance.shared;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/** 功能前提尽量走现有用例，设定隔离场景时不修改共享开发样例。 */
public final class AcceptanceFixtures {
    public static final String CLASS_ONE = "软件工程 2401 班";
    public static final String CLASS_TWO = "软件工程 2402 班";
    public static final String FIRST_STUDENT = "24068240101";

    private AcceptanceFixtures() {}

    public static List<JsonNode> rows(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).toList();
    }

    public static Cookie student(AcceptanceCase scenario, String studentNo) {
        Cookie cookie = scenario.login(studentNo, studentNo.substring(studentNo.length() - 6));
        assertThat(scenario.status()).isEqualTo(200);
        return cookie;
    }

    public static void setDraftScore(AcceptanceCase scenario, String courseCode, String className,
                                     String studentNo, Integer score) {
        scenario.jdbc().update("""
            UPDATE grade g JOIN grade_sheet sh ON sh.id = g.sheet_id
            SET g.score = ?, g.zero_reason = CASE WHEN ? = 0 THEN 'ABSENT' ELSE NULL END
            WHERE sh.course_id = ? AND sh.class_group_id = ? AND g.student_id = ?
            """, score, score, scenario.courseId(courseCode), scenario.classId(className),
            scenario.studentId(studentNo));
    }

    public static void publish(AcceptanceCase scenario, String courseCode, String className, Cookie actor,
                               String selectedStudent, int selectedScore) {
        String path = scenario.sheetPath(scenario.courseId(courseCode), scenario.classId(className));
        JsonNode sheet = scenario.call("GET", path, actor, null);
        assertThat(scenario.status()).isEqualTo(200);
        var updates = new ArrayList<Map<String, Object>>();
        for (JsonNode row : sheet.path("rows")) {
            int score = row.path("studentNo").asText().equals(selectedStudent) ? selectedScore
                : row.path("score").asInt(60);
            Map<String, Object> item = new java.util.HashMap<>();
            item.put("studentId", row.path("studentId").asLong());
            item.put("score", score);
            // 0 分必须在确认前标注原因，否则会被业务规则拒绝。
            if (score == 0) item.put("zeroReason", "ABSENT");
            updates.add(item);
        }
        JsonNode saved = scenario.call("PUT", path, actor,
            Map.of("expectedVersion", sheet.path("version").asInt(), "items", updates));
        assertThat(scenario.status()).isEqualTo(200);
        scenario.call("POST", path + "/confirm", actor, Map.of("expectedVersion", saved.path("version").asInt()));
        assertThat(scenario.status()).isEqualTo(200);
    }
}
