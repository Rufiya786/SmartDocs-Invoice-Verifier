package com.rufiya.invoiceverifier.dto;

import com.rufiya.invoiceverifier.model.ReviewDecision;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @NotNull(message = "decision is required (DATA_CONFIRMED, REJECTED or ESCALATED)") ReviewDecision decision,
        @Size(max = 2000) String notes) {
}
