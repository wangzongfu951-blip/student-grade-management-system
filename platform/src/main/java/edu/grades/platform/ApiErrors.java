package edu.grades.platform;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiErrors {
    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    public record ErrorResponseBody(String code, String message, List<?> details) {}

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponseBody> handleDomainError(ApiException error) {
        return response(error.status().value(), error.code(), error.getMessage(), error.details());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseBody> handleFieldValidation(MethodArgumentNotValidException error) {
        // 拒绝值可能是密码，响应只包含出错字段。
        List<Map<String, String>> details = error.getBindingResult().getFieldErrors().stream()
            .map(fieldError -> Map.of("field", fieldError.getField()))
            .distinct().toList();
        return response(400, "VALIDATION_FAILED", "参数校验失败", details);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponseBody> handleUnreadableRequest() {
        return response(400, "VALIDATION_FAILED", "请求格式不正确", List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseBody> handleUnexpectedError(Exception error) {
        if (error instanceof ErrorResponse frameworkError && frameworkError.getStatusCode().is4xxClientError()) {
            int status = frameworkError.getStatusCode().value();
            boolean missing = status == HttpStatus.NOT_FOUND.value();
            return response(status, missing ? "RESOURCE_NOT_FOUND" : "VALIDATION_FAILED",
                missing ? "请求的资源不存在" : "请求无法处理", List.of());
        }
        // 内部异常仅记录类型，避免框架异常把请求参数或数据库凭据写入日志。
        log.error("请求处理失败 [exceptionType={}]", error.getClass().getSimpleName());
        String traceId = MDC.get("traceId");
        return response(500, "INTERNAL_ERROR", "服务暂时不可用",
            traceId == null ? List.of() : List.of(Map.of("traceId", traceId)));
    }

    private ResponseEntity<ErrorResponseBody> response(int status, String code, String message, List<?> details) {
        return ResponseEntity.status(status).body(new ErrorResponseBody(code, message, details));
    }
}
