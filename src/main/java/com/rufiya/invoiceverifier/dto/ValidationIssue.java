package com.rufiya.invoiceverifier.dto;

public record ValidationIssue(String severity, String type, String field, String message) {
}
