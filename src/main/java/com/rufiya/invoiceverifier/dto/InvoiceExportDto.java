package com.rufiya.invoiceverifier.dto;

import java.time.LocalDateTime;
import java.util.List;

public record InvoiceExportDto(LocalDateTime exportedAt, String note, InvoiceDetailDto invoice,
                               ValidationResult validation, DuplicateResult duplicates,
                               List<AuditEntryDto> history) {
}
