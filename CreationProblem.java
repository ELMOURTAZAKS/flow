package com.ticketflow.booking_service.creation;

import lombok.Getter;

@Getter
public class CreationProblem extends RuntimeException {
    private final int status;
    private final String code;

    public CreationProblem(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }
}
