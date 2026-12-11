package com.aidoc.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        String firstMessage = "Dữ liệu nhập vào không hợp lệ";
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            if (fieldErrors.isEmpty() && error.getDefaultMessage() != null) {
                firstMessage = error.getDefaultMessage();
            }
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(Map.of(
                "error", firstMessage,
                "fieldErrors", fieldErrors
        ));
    }

    @ExceptionHandler(com.aidoc.service.ChatRateLimiter.RateLimitExceededException.class)
    public ResponseEntity<Map<String, Object>> handleRateLimit(com.aidoc.service.ChatRateLimiter.RateLimitExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
                .body(Map.of("error", ex.getMessage(), "retryAfterSeconds", ex.getRetryAfterSeconds()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleMaxSizeException(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Map.of("error", "Dung lượng file vượt quá giới hạn tối đa 50MB."));
    }
}

