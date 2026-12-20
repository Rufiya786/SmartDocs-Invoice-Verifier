package com.rufiya.invoiceverifier.dto;

import com.rufiya.invoiceverifier.model.InvoiceStatus;
import com.rufiya.invoiceverifier.model.ReviewDecision;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record InvoiceSummaryDto(
        Long id,
        String originalFileName,
        String fileType,
        InvoiceStatus status,
        String extractionMethod,
        String failureReason,
        LocalDateTime uploadedAt,
        String vendorName,
        String invoiceNumber,
        BigDecimal grandTotal,
        String currency,
        ReviewDecision reviewDecision) {
}
