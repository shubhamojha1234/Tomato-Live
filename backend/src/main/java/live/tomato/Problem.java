package live.tomato;

import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

class Problem extends RuntimeException {
  final int code;

  Problem(int code, String message) {
    super(message);
    this.code = code;
  }

  static void require(boolean ok, int code, String message) {
    if (!ok) throw new Problem(code, message);
  }

  static Map<String, Object> error(int code, String message) {
    return Map.of("error", Map.of("code", code, "message", message));
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(Exception.class)
  ResponseEntity<?> handle(Exception e) {
    int code = 500;
    String msg = "Unexpected server error";
    if (e instanceof Problem p) {
      code = p.code;
      msg = p.getMessage();
    } else if (e instanceof MethodArgumentNotValidException v) {
      code = 400;
      var field = v.getBindingResult().getFieldError();
      msg = field == null ? "Invalid request" : field.getField() + " " + field.getDefaultMessage();
    } else if (e instanceof HttpMessageNotReadableException
        || e instanceof org.springframework.beans.TypeMismatchException) {
      code = 400;
      msg = "Malformed request";
    } else if (e instanceof DataIntegrityViolationException) {
      code = 409;
      msg = "Record already exists or constraint violated";
    } else if (e instanceof ErrorResponse r) {
      code = r.getStatusCode().value();
      msg = Objects.toString(r.getBody().getDetail(), "Invalid request");
    } else LoggerFactory.getLogger(Errors.class).error("Request failed", e);
    return ResponseEntity.status(code)
        .contentType(MediaType.APPLICATION_JSON)
        .body(Problem.error(code, msg));
  }
}
