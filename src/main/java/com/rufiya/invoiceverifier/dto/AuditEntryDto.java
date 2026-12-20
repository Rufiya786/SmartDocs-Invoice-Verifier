package com.rufiya.invoiceverifier.dto;

import java.time.LocalDateTime;

public record AuditEntryDto(Long id, String action, String fieldName, String oldValue,
                            String newValue, LocalDateTime changedAt) {
}
