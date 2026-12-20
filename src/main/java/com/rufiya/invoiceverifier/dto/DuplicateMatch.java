package com.rufiya.invoiceverifier.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DuplicateMatch(Long invoiceId, String originalFileName, String vendorName,
                             String invoiceNumber, LocalDate invoiceDate, BigDecimal grandTotal,
                             String matchType, String reason) {
}
