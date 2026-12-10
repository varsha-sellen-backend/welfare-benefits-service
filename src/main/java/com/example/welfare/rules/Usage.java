package com.example.welfare.rules;

/** What an employee has already been allocated this benefit year, in total and in one category. */
public record Usage(long yearTotalMinor, long categoryTotalMinor) {
}
