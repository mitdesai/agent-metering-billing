package dev.metering.web;

/** The request is malformed or breaks a rule. Answered with 400; nothing is recorded. */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
