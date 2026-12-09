package com.ticketflow.booking_service.exception;

import com.ticketflow.booking_service.service.BookingService.InvalidEventResponse;
import com.ticketflow.booking_service.web.CorrelationIdFilter;
import feign.FeignException;
import com.ticketflow.booking_service.creation.CreationProblem;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(CreationProblem.class)
    ResponseEntity<ProblemDetail> creation(CreationProblem error, HttpServletRequest request) {
        ProblemDetail body = problem(HttpStatus.valueOf(error.getStatus()), "Booking creation could not complete.", request);
        body.setProperty("code", error.getCode());
        var response = ResponseEntity.status(error.getStatus());
        if ("creation_in_progress".equals(error.getCode())) response.header("Retry-After", "1");
        return response.body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail malformedBody(HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request body.", request);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HandlerMethodValidationException.class})
    ProblemDetail invalidInput(HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid event identifier.", request);
    }

    @ExceptionHandler(FeignException.NotFound.class)
    ProblemDetail missingEvent(HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Event not found.", request);
    }

    @ExceptionHandler({FeignException.class, InvalidEventResponse.class, TimeoutException.class,
            CallNotPermittedException.class, RejectedExecutionException.class})
    ProblemDetail unavailable(HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Event lookup is temporarily unavailable.", request);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail databaseUnavailable(HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Booking storage is temporarily unavailable.", request);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(HttpServletRequest request) {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected server error.", request);
    }

    private ProblemDetail problem(HttpStatus status, String detail, HttpServletRequest request) {
        return ApiProblems.create(status, detail, request.getAttribute(CorrelationIdFilter.ATTRIBUTE));
    }
}
