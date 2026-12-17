package com.servicescheduler.common.exception;

import org.springframework.http.HttpStatus;

public class DomainValidationException extends BusinessException {

    public DomainValidationException(String code, String message) {
        super(HttpStatus.BAD_REQUEST, code, message);
    }
}
