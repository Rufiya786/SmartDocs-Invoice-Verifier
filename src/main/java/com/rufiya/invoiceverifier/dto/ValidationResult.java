package com.rufiya.invoiceverifier.dto;

import java.util.List;

public record ValidationResult(Long invoiceId, boolean passed, int errorCount,
                               int warningCount, List<ValidationIssue> issues) {
}
