package lk.ousl.pulsehealth;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import lk.ousl.pulsehealth.Api.ErrorBody;

class ApiProblem extends RuntimeException {
    final HttpStatus status;
    final String code;

    ApiProblem(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ApiProblem.class)
    ResponseEntity<ErrorBody> business(ApiProblem error) {
        return ResponseEntity.status(error.status).body(new ErrorBody(false, error.getMessage(), error.code));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
                       MethodArgumentNotValidException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody invalidRequest() {
        return new ErrorBody(false, "Check the UUIDs, required fields and date format", "INVALID_REQUEST");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ErrorBody conflict() {
        return new ErrorBody(false, "A conflicting record already exists", "RECORD_CONFLICT");
    }
}
