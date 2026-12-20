package com.rufiya.invoiceverifier.model;

public enum InvoiceStatus {
    PROCESSING,
    READY_FOR_REVIEW,
    NEEDS_REVIEW,
    DUPLICATE_WARNING,
    VALIDATION_FAILED,
    EXTRACTION_FAILED
}
