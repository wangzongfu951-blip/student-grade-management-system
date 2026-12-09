package edu.grades.course;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import edu.grades.platform.ApiException;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** 只在鉴权成功后解析课程写入参数，因此错误参数不会抢先返回。 */
@Component
class CourseRequests {
    private static final String COURSE_CODE = "[A-Z0-9-]{2,20}";
    private static final String STUDENT_NO = "[A-Za-z0-9]{4,32}";
    private final ObjectReader json;
    private final Validator validator;

    CourseRequests(ObjectMapper mapper, Validator validator) {
        this.json = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.validator = validator;
    }

    CourseInput newCourse(byte[] body) {
        JsonNode data = object(body);
        CourseInput input = courseInput(data);
        check(new NewCourseRequest(input.code(), input.name(), input.termId(), input.credits(), input.category()));
        return input;
    }

    CourseInput editCourse(byte[] body) {
        CourseInput input = courseInput(object(body));
        check(new UpdateCourseRequest(input.code(), input.name(), input.termId(), input.credits(), input.category()));
        return input;
    }

    String studentNo(byte[] body) {
        String studentNo = string(object(body), "studentNo");
        return check(new AddMemberRequest(studentNo)).studentNo();
    }

    long classId(byte[] body) {
        JsonNode value = object(body).get("classId");
        if (value != null && (!value.isIntegralNumber() || !value.canConvertToLong())) {
            throw invalid("classId", "必须是整数");
        }
        return check(new AddClassRequest(value == null ? null : value.longValue())).classId();
    }

    private static CourseInput courseInput(JsonNode data) {
        String code = string(data, "code");
        String name = string(data, "name");
        Long termId = integer(data, "termId");
        BigDecimal credits = decimal(data, "credits");
        String category = categoryValue(data);
        return new CourseInput(code, name == null ? null : name.strip(), termId, credits, category);
    }

    private static String categoryValue(JsonNode data) {
        String value = string(data, "category");
        return value == null ? null : value.strip().toUpperCase(java.util.Locale.ROOT);
    }

    private static Long integer(JsonNode data, String field) {
        JsonNode value = data.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToLong()) throw invalid(field, "必须是整数");
        return value.longValue();
    }

    private static BigDecimal decimal(JsonNode data, String field) {
        JsonNode value = data.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isNumber()) throw invalid(field, "必须是数字");
        return value.decimalValue();
    }

    private static String string(JsonNode data, String field) {
        JsonNode value = data.get(field);
        if (value != null && !value.isTextual()) {
            throw invalid(field, "必须是字符串");
        }
        return value == null ? null : value.textValue();
    }

    private JsonNode object(byte[] body) {
        if (body == null) throw invalid(null, "请求体不能为空");
        try {
            JsonNode data = json.readTree(body);
            if (data == null || !data.isObject()) throw invalid(null, "请求体必须是 JSON 对象");
            return data;
        } catch (IOException ignored) {
            throw invalid(null, "请求格式不正确");
        }
    }

    private <T> T check(T request) {
        var failures = validator.validate(request).stream()
                .sorted(Comparator.comparing(failure -> failure.getPropertyPath().toString()))
                .map(failure -> Map.of("field", failure.getPropertyPath().toString(), "reason", failure.getMessage()))
                .toList();
        if (!failures.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过", failures);
        }
        return request;
    }

    private static ApiException invalid(String field, String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                field == null ? reason : "参数校验未通过",
                field == null ? List.of() : List.of(Map.of("field", field, "reason", reason)));
    }

    record CourseInput(String code, String name, Long termId, BigDecimal credits, String category) {}

    private record NewCourseRequest(
            @NotNull(message = "不能为空") @Pattern(regexp = COURSE_CODE, message = "须为 2–20 位大写字母、数字或连字符")
            String code,
            @NotBlank(message = "不能为空") @Size(max = 128, message = "最多 128 个字符") String name,
            @Positive(message = "学期编号必须为正整数") Long termId,
            @DecimalMin(value = "0.5", message = "最少 0.5 学分") @DecimalMax(value = "20.0", message = "最多 20 学分") BigDecimal credits,
            @Pattern(regexp = "REQUIRED|ELECTIVE", message = "须为必修或选修") String category) {}

    private record UpdateCourseRequest(
            @Pattern(regexp = COURSE_CODE, message = "须为 2–20 位大写字母、数字或连字符") String code,
            @Size(min = 1, max = 128, message = "须为 1–128 个字符") String name,
            @Positive(message = "学期编号必须为正整数") Long termId,
            @DecimalMin(value = "0.5", message = "最少 0.5 学分") @DecimalMax(value = "20.0", message = "最多 20 学分") BigDecimal credits,
            @Pattern(regexp = "REQUIRED|ELECTIVE", message = "须为必修或选修") String category) {}

    private record AddMemberRequest(
            @NotNull(message = "不能为空") @Pattern(regexp = STUDENT_NO, message = "须为 4–32 位数字或字母")
            String studentNo) {}

    private record AddClassRequest(@NotNull(message = "不能为空") Long classId) {}
}
