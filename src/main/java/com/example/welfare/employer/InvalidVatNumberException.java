package com.example.welfare.employer;

public class InvalidVatNumberException extends RuntimeException {

    public InvalidVatNumberException(String message) {
        super(message);
    }
}
