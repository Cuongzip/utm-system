package com.utm.starter.exception;

import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.BaseBusinessException;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.viewmodel.error.ErrorVm;
import com.utm.contracts.viewmodel.error.FieldErrorVm;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@ControllerAdvice
@Slf4j
public class ApiExceptionHandler {
    private static final String ERROR_LOG_FORMAT = "Error: URI: {}, ErrorCode: {}, Message: {}";
    private static final String INVALID_REQUEST_INFORMATION_MESSAGE = "Request information is not valid";
    private static final Set<String> IGNORED_CONSTRAINT_ATTRIBUTES =
            Set.of("message", "groups", "payload", "flags", "inclusive");

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ErrorVm> handleNotFoundException(NotFoundException ex, WebRequest request) {
        return buildBusinessResponse(HttpStatus.NOT_FOUND, ex, request, 404);
    }

    @ExceptionHandler(DuplicatedException.class)
    protected ResponseEntity<ErrorVm> handleDuplicated(DuplicatedException ex, WebRequest request) {
        return buildBusinessResponse(HttpStatus.CONFLICT, ex, request, 409);
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ErrorVm> handleBadRequestException(BadRequestException ex, WebRequest request) {
        return buildBusinessResponse(HttpStatus.BAD_REQUEST, ex, request, 400);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    protected ResponseEntity<ErrorVm> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;

        List<FieldErrorVm> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::toFieldErrorVm)
                .toList();

        return buildStandardResponse(status, "VALIDATION_FAILED", INVALID_REQUEST_INFORMATION_MESSAGE,
                Collections.emptyMap(), errors, request, 400);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    protected ResponseEntity<ErrorVm> handleHandlerMethodValidationException(HandlerMethodValidationException ex) {
        HttpStatus status = HttpStatus.BAD_REQUEST;

        List<FieldErrorVm> errors = ex.getAllErrors().stream()
                .map(error -> {
                    if (error instanceof FieldError fieldError) {
                        return toFieldErrorVm(fieldError);
                    }
                    String[] codes = error.getCodes();
                    String code = (codes != null && codes.length > 0) ? toUpperSnakeCase(codes[0]) : "INVALID_VALUE";
                    return new FieldErrorVm("object", code, Collections.emptyMap(), error.getDefaultMessage());
                }).toList();

        return buildStandardResponse(status, "VALIDATION_FAILED", INVALID_REQUEST_INFORMATION_MESSAGE,
                Collections.emptyMap(), errors, null, status.value());
    }

    @ExceptionHandler({ ConstraintViolationException.class })
    public ResponseEntity<ErrorVm> handleConstraintViolation(ConstraintViolationException ex) {
        HttpStatus status = HttpStatus.BAD_REQUEST;

        List<FieldErrorVm> errors = ex.getConstraintViolations().stream()
                .map(this::toFieldErrorVm)
                .toList();

        return buildStandardResponse(status, "VALIDATION_FAILED", INVALID_REQUEST_INFORMATION_MESSAGE,
                Collections.emptyMap(), errors, null, 400);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorVm> handleIllegalArgumentException(IllegalArgumentException ex, WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : INVALID_REQUEST_INFORMATION_MESSAGE;
        return buildStandardResponse(status, "INVALID_ARGUMENT", detail,
                Collections.emptyMap(), Collections.emptyList(), request, 400);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorVm> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        return buildStandardResponse(status, "MALFORMED_REQUEST", "Malformed JSON request or invalid field value",
                Collections.emptyMap(), Collections.emptyList(), request, 400);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorVm> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex,
            WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        String detail = "Invalid value for parameter '" + ex.getName() + "'";
        return buildStandardResponse(status, "INVALID_ARGUMENT", detail,
                Map.of("parameterName", ex.getName()), Collections.emptyList(), request, 400);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorVm> handleDataIntegrityViolationException(DataIntegrityViolationException ex,
            WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        log.warn("Database constraint violation at {}: {}", request != null ? getServletPath(request) : "unknown",
                ex.getMessage());
        return buildStandardResponse(status, "DATA_INTEGRITY_VIOLATION", "Database constraint violation",
                Collections.emptyMap(), Collections.emptyList(), request, 400);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    protected ResponseEntity<ErrorVm> handleMissingParams(MissingServletRequestParameterException e,
            WebRequest request) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        return buildStandardResponse(status, "MISSING_PARAMETER", e.getMessage(),
                Map.of("parameterName", e.getParameterName()), Collections.emptyList(), request, 400);
    }

    @ExceptionHandler({
            org.springframework.security.authorization.AuthorizationDeniedException.class,
            org.springframework.security.access.AccessDeniedException.class,
            com.utm.contracts.exception.AccessDeniedException.class
    })
    public ResponseEntity<ErrorVm> handleAccessDeniedException(Exception ex, WebRequest request) {
        HttpStatus status = HttpStatus.FORBIDDEN;
        String message = ex.getMessage() != null && !ex.getMessage().isBlank() ? ex.getMessage() : "Access Denied";

        return buildStandardResponse(status, "ACCESS_DENIED", message,
                Collections.emptyMap(), Collections.emptyList(), request, 403);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorVm> handleNoResourceFound(NoResourceFoundException ex, WebRequest request) {
        HttpStatus status = HttpStatus.NOT_FOUND;
        return buildStandardResponse(status, "RESOURCE_NOT_FOUND", ex.getMessage(),
                Collections.emptyMap(), Collections.emptyList(), request, 404);
    }

    @ExceptionHandler(Exception.class)
    protected ResponseEntity<ErrorVm> handleOtherException(Exception ex, WebRequest request) {
        String path = request != null ? getServletPath(request) : "unknown";
        if (isClientDisconnect(ex)) {
            log.debug("Client disconnected before response completed at [{}]: {}", path, ex.getMessage());
            return null;
        }

        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;

        log.error("Unhandled server exception at [{}]: ", path, ex);

        ErrorVm errorVm = new ErrorVm(
                status.toString(),
                "INTERNAL_SERVER_ERROR",
                status.getReasonPhrase(),
                "An unexpected internal error occurred",
                Collections.emptyMap(),
                Collections.emptyList());
        return ResponseEntity.status(status).body(errorVm);
    }

    private FieldErrorVm toFieldErrorVm(FieldError fieldError) {
        String code = toUpperSnakeCase(fieldError.getCode());
        Map<String, Object> params = Collections.emptyMap();

        try {
            if (fieldError.contains(ConstraintViolation.class)) {
                ConstraintViolation<?> violation = fieldError.unwrap(ConstraintViolation.class);
                if (violation != null && violation.getConstraintDescriptor() != null) {
                    params = extractConstraintParams(violation);
                    if ("INVALID_VALUE".equals(code)) {
                        String annotationName = violation.getConstraintDescriptor()
                                .getAnnotation()
                                .annotationType()
                                .getSimpleName();
                        code = toUpperSnakeCase(annotationName);
                    }
                }
            }
        } catch (Exception ignored) {
        }

        return new FieldErrorVm(fieldError.getField(), code, params, fieldError.getDefaultMessage());
    }

    private FieldErrorVm toFieldErrorVm(ConstraintViolation<?> violation) {
        String field = violation.getPropertyPath() != null ? violation.getPropertyPath().toString() : "unknown";
        String code = "INVALID_VALUE";
        if (violation.getConstraintDescriptor() != null
                && violation.getConstraintDescriptor().getAnnotation() != null) {
            code = toUpperSnakeCase(
                    violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName());
        }
        Map<String, Object> params = extractConstraintParams(violation);
        return new FieldErrorVm(field, code, params, violation.getMessage());
    }

    private Map<String, Object> extractConstraintParams(ConstraintViolation<?> violation) {
        if (violation.getConstraintDescriptor() == null
                || violation.getConstraintDescriptor().getAttributes() == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : violation.getConstraintDescriptor().getAttributes().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (IGNORED_CONSTRAINT_ATTRIBUTES.contains(key)) {
                continue;
            }
            if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                result.put(key, value);
            }
        }
        return result.isEmpty() ? Collections.emptyMap() : result;
    }

    private static String toUpperSnakeCase(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return "INVALID_VALUE";
        }
        String trimmed = rawCode.trim();
        if (trimmed.contains("_") && trimmed.equals(trimmed.toUpperCase(Locale.ROOT))) {
            return trimmed;
        }
        return trimmed
                .replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_+|_+$", "")
                .toUpperCase(Locale.ROOT);
    }

    private boolean isClientDisconnect(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof AsyncRequestNotUsableException
                    || "ClientAbortException".equals(current.getClass().getSimpleName())) {
                return true;
            }
            if (current instanceof IOException && current.getMessage() != null) {
                String msg = current.getMessage();
                if (msg.contains("Broken pipe")
                        || msg.contains("Connection reset by peer")
                        || msg.contains("An established connection was aborted")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private String getServletPath(WebRequest webRequest) {
        if (webRequest instanceof ServletWebRequest servletRequest) {
            return servletRequest.getRequest().getServletPath();
        }
        return "unknown";
    }

    private ResponseEntity<ErrorVm> buildBusinessResponse(HttpStatus status, BaseBusinessException ex,
            WebRequest request, int statusCode) {
        String errorCode = ex.getErrorCode() != null ? ex.getErrorCode() : status.name();
        String detail = ex.getMessage();
        Map<String, Object> params = ex.getParams();

        ErrorVm errorVm = new ErrorVm(
                status.toString(),
                errorCode,
                status.getReasonPhrase(),
                detail,
                params,
                Collections.emptyList());

        log.warn("Error: URI: {}, Status: {}, ErrorCode: {}, Message: {}, Params: {}",
                request != null ? this.getServletPath(request) : "unknown", statusCode, errorCode, detail, params);

        return ResponseEntity.status(status).body(errorVm);
    }

    private ResponseEntity<ErrorVm> buildStandardResponse(HttpStatus status, String errorCode, String detail,
            Map<String, Object> params, List<FieldErrorVm> errors,
            WebRequest request, int statusCode) {
        ErrorVm errorVm = new ErrorVm(
                status.toString(),
                errorCode,
                status.getReasonPhrase(),
                detail,
                params,
                errors != null ? errors : Collections.emptyList());

        if (request != null) {
            log.warn(ERROR_LOG_FORMAT, this.getServletPath(request), statusCode, detail);
        }
        return ResponseEntity.status(status).body(errorVm);
    }
}
