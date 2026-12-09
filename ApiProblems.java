package com.ticketflow.booking_service.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

public final class ApiProblems {
    private ApiProblems() {
    }

    public static ProblemDetail create(HttpStatus status, String detail, Object correlationId) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("correlationId", correlationId);
        return problem;
    }
}
