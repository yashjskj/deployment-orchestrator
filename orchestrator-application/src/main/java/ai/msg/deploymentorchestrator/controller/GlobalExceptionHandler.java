package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.exception.ConflictException;
import ai.msg.deploymentorchestrator.exception.ForbiddenException;
import ai.msg.deploymentorchestrator.exception.JenkinsTokenException;
import ai.msg.deploymentorchestrator.exception.NotFoundException;
import ai.msg.deploymentorchestrator.exception.UpstreamException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;


/**
 * Turns exceptions into JSON the frontend can show verbatim.
 *
 * The messages here are written to be read by an operator mid-release — "host X is not configured
 * for engine Y", not "validation failed" — so the UI can surface them directly instead of having
 * to invent its own explanation.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LogManager.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(NotFoundException e) {
        return body(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<Map<String, Object>> badRequest(BadRequestException e) {
        return body(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Map<String, Object>> conflict(ConflictException e) {
        return body(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<Map<String, Object>> forbidden(ForbiddenException e) {
        return body(HttpStatus.FORBIDDEN, e.getMessage());
    }

    /**
     * 403, never 401: the frontend treats 401 as "session expired" and signs the user out, which
     * is the wrong answer to "your Jenkins token is bad". The {@code code} is what the UI keys on
     * to open the token dialog.
     */
    @ExceptionHandler(JenkinsTokenException.class)
    public ResponseEntity<Map<String, Object>> jenkinsToken(JenkinsTokenException e) {
        ResponseEntity<Map<String, Object>> response = body(HttpStatus.FORBIDDEN, e.getMessage());
        response.getBody().put("code", e.getReason().name());
        return response;
    }

    @ExceptionHandler(UpstreamException.class)
    public ResponseEntity<Map<String, Object>> upstream(UpstreamException e) {
        return body(HttpStatus.BAD_GATEWAY, e.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> accessDenied(AccessDeniedException e) {
        return body(HttpStatus.FORBIDDEN, "Your role does not allow this action");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return body(HttpStatus.BAD_REQUEST, detail.isBlank() ? "Invalid request" : detail);
    }

    /** Malformed or unparseable JSON is the caller's problem, not a server fault. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
        log.debug("Unreadable request body: {}", e.getMessage());
        return body(HttpStatus.BAD_REQUEST, "Request body could not be parsed as JSON");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception e) {
        // Spring's own exceptions already carry the status they mean — a missing static resource is
        // a 404, an unsupported method a 405, an unacceptable Accept header a 406. They are matched
        // on the ErrorResponse *interface* rather than by class, because NoResourceFoundException
        // implements it without extending ErrorResponseException; keying on the exception types
        // would silently miss that one, and the next one Spring adds. Reporting these as 500s would
        // tell the caller the server is broken and fill the log with stack traces for every bot
        // that asks for /favicon.ico.
        if (e instanceof ErrorResponse errorResponse) {
            HttpStatus status = HttpStatus.resolve(errorResponse.getStatusCode().value());
            if (status == null) status = HttpStatus.INTERNAL_SERVER_ERROR;
            String detail = errorResponse.getBody().getDetail();
            log.debug("{}: {}", status, e.getMessage());
            return body(status, detail == null ? status.getReasonPhrase() : detail);
        }

        // Log the stack trace, return only the message: internals belong in the log, not in a
        // browser, but a bare "internal error" leaves the operator with nothing to act on.
        log.error("Unhandled error: {}", e.getMessage(), e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR,
                e.getMessage() == null ? "Unexpected server error" : e.getMessage());
    }

    private ResponseEntity<Map<String, Object>> body(HttpStatus status, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", Instant.now().toString());
        payload.put("status", status.value());
        payload.put("error", status.getReasonPhrase());
        payload.put("message", message);
        return ResponseEntity.status(status).body(payload);
    }
}
