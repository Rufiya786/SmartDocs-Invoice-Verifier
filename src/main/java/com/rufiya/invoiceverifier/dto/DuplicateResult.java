package com.rufiya.invoiceverifier.dto;

import java.util.List;

public record DuplicateResult(Long invoiceId, boolean possibleDuplicate, List<DuplicateMatch> matches) {
}
