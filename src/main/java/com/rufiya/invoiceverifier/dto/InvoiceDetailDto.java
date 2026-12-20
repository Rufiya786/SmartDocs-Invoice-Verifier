package com.rufiya.invoiceverifier.dto;

import com.rufiya.invoiceverifier.model.InvoiceStatus;
import com.rufiya.invoiceverifier.model.ReviewDecision;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record InvoiceDetailDto(
        Long id,
        String originalFileName,
        String fileType,
        InvoiceStatus status,
        String extractionMethod,
        String failureReason,
        LocalDateTime uploadedAt,
        String vendorName,
        String vendorAddress,
        String invoiceNumber,
        LocalDate invoiceDate,
        LocalDate dueDate,
        String purchaseOrderNumber,
        String currency,
        BigDecimal subtotal,
        BigDecimal tax,
        BigDecimal discount,
        BigDecimal grandTotal,
        List<InvoiceItemDto> items,
        ReviewDecision reviewDecision,
        String reviewNotes,
        LocalDateTime reviewedAt) {
}
