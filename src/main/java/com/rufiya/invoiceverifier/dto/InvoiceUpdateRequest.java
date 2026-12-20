package com.rufiya.invoiceverifier.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceUpdateRequest(
        @Size(max = 255) String vendorName,
        @Size(max = 1000) String vendorAddress,
        @Size(max = 100) String invoiceNumber,
        LocalDate invoiceDate,
        LocalDate dueDate,
        @Size(max = 100) String purchaseOrderNumber,
        @Size(max = 10) String currency,
        @PositiveOrZero BigDecimal subtotal,
        @PositiveOrZero BigDecimal tax,
        @PositiveOrZero BigDecimal discount,
        @PositiveOrZero BigDecimal grandTotal,
        @Valid List<ItemRequest> items) {

    public record ItemRequest(
            @Size(max = 1000) String description,
            @PositiveOrZero BigDecimal quantity,
            @PositiveOrZero BigDecimal unitPrice,
            @PositiveOrZero BigDecimal lineTotal) {
    }
}
