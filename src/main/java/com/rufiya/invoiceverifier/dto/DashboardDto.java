package com.rufiya.invoiceverifier.dto;

public record DashboardDto(long totalInvoices, long readyForReview, long needsReview,
                           long duplicateWarnings, long validationFailed, long extractionFailed,
                           long processing, long reviewed) {
}
