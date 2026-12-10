package com.example.welfare.employer;

public class EmployerNotActiveException extends RuntimeException {

    public EmployerNotActiveException(String message) {
        super(message);
    }
}
