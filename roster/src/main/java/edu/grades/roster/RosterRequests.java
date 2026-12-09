package edu.grades.roster;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.grades.platform.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** 校验目录请求，同时保留 PATCH 中 classId 省略和显式 null 的区别。 */
final class RosterRequests {
    private RosterRequests() {}

    record ClassNameRequest(@Size(min = 1, max = 64, message = "名称须为 1–64 个字符") String name) {}

    record StudentFields(
        @Size(min = 1, max = 64, message = "姓名须为 1–64 个字符") String name,
        @Pattern(regexp = "[a-zA-Z0-9]{4,32}", message = "学号须为 4–32 位字母或数字") String studentNo
    ) {}

    record StudentQuery(
        @Min(value = 1, message = "页码须大于等于 1") int page,
        @Min(value = 1, message = "每页条数须为 1–100") @Max(value = 100, message = "每页条数须为 1–100") int size
    ) {}

    static JsonNode object(ObjectMapper mapper, byte[] rawBody) {
        // 收到原始内容后再解析，使角色与资源检查优先于参数校验。
        try {
            JsonNode body = rawBody == null ? null
                : mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(rawBody);
            if (body != null && body.isObject()) {
                return body;
            }
        } catch (IOException ignored) {
            // 无效 JSON 与其他非对象请求统一返回字段级错误。
        }
        throw invalid("body", "须为 JSON 对象");
    }

    static String text(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            throw invalid(field, "不能为空");
        }
        if (!value.isTextual()) {
            throw invalid(field, "须为字符串");
        }
        return value.textValue().strip();
    }

    static long id(String raw, String field) {
        try {
            long id = Long.parseLong(raw);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // 非法路径及查询参数统一生成字段级错误。
        }
        throw invalid(field, "须为正整数");
    }

    static Long classId(JsonNode body) {
        JsonNode value = body.get("classId");
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw invalid("classId", "须为正整数或 null");
        }
        return value.longValue();
    }

    static int pageValue(String raw, int fallback, String field) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            throw invalid(field, "须为整数");
        }
    }

    static <T> T validated(Validator validator, T value) {
        var errors = validator.validate(value).stream()
            .sorted(Comparator.comparing(item -> item.getPropertyPath().toString()))
            .map(RosterRequests::detail).distinct().toList();
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过", errors);
        }
        return value;
    }

    private static Map<String, String> detail(ConstraintViolation<?> error) {
        return Map.of("field", error.getPropertyPath().toString(), "reason", error.getMessage());
    }

    private static ApiException invalid(String field, String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
            List.of(Map.of("field", field, "reason", reason)));
    }
}
