package com.rufiya.invoiceverifier.dto;

import java.math.BigDecimal;

public record InvoiceItemDto(Long id, String description, BigDecimal quantity,
                             BigDecimal unitPrice, BigDecimal lineTotal) {
}
