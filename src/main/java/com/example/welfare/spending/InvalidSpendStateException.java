package com.example.welfare.spending;

public class InvalidSpendStateException extends RuntimeException {

    public InvalidSpendStateException(String message) {
        super(message);
    }
}
