package com.example.taskmanagement.exception;

public class DependencyNotCompletedException extends RuntimeException {
    public DependencyNotCompletedException(String message) {
        super(message);
    }
}
