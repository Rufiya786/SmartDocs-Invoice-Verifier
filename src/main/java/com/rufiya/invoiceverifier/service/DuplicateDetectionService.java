package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.dto.DuplicateMatch;
import com.rufiya.invoiceverifier.dto.DuplicateResult;
import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.repository.InvoiceRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds POSSIBLE duplicates. A duplicate needs the SAME VENDOR first.
 * The same invoice number from a different vendor is never treated as a duplicate.
 * The system only warns; a human decides.
 */
@Service
public class DuplicateDetectionService {

    private static final Set<String> COMPANY_WORDS = Set.of(
            "ltd", "limited", "pvt", "private", "inc", "llc", "co", "corp", "company");

    private final InvoiceRepository invoiceRepository;

    public DuplicateDetectionService(InvoiceRepository invoiceRepository) {
        this.invoiceRepository = invoiceRepository;
    }

    public DuplicateResult findDuplicates(Invoice inv) {
        List<DuplicateMatch> matches = new ArrayList<>();
        String vendor = normalizeVendor(inv.getVendorName());
        if (vendor.isEmpty()) {
            // Without a vendor name we cannot say whose invoice it is, so no duplicate check.
            return new DuplicateResult(inv.getId(), false, matches);
        }
        String number = normalizeNumber(inv.getInvoiceNumber());

        for (Invoice other : invoiceRepository.findAll()) {
            if (Objects.equals(other.getId(), inv.getId())) {
                continue;
            }
            if (!vendor.equals(normalizeVendor(other.getVendorName()))) {
                continue;
            }
            boolean sameNumber = !number.isEmpty() && number.equals(normalizeNumber(other.getInvoiceNumber()));
            boolean sameDate = inv.getInvoiceDate() != null
                    && inv.getInvoiceDate().equals(other.getInvoiceDate());
            boolean sameAmount = inv.getGrandTotal() != null && other.getGrandTotal() != null
                    && inv.getGrandTotal().compareTo(other.getGrandTotal()) == 0;

            if (sameNumber && sameAmount) {
                matches.add(match(other, "EXACT", "Same vendor, same invoice number and same amount."));
            } else if (sameNumber) {
                matches.add(match(other, "SAME_NUMBER",
                        "Same vendor and invoice number, but the amount differs. Check if it is a corrected invoice."));
            } else if (sameDate && sameAmount) {
                matches.add(match(other, "SAME_DATE_AMOUNT",
                        "Same vendor, invoice date and amount, but the invoice number is different or missing."));
            }
        }
        return new DuplicateResult(inv.getId(), !matches.isEmpty(), matches);
    }

    private DuplicateMatch match(Invoice o, String type, String reason) {
        return new DuplicateMatch(o.getId(), o.getOriginalFileName(), o.getVendorName(),
                o.getInvoiceNumber(), o.getInvoiceDate(), o.getGrandTotal(), type, reason);
    }

    // "Greenfield Office Supplies Ltd." and "GREENFIELD office supplies" count as the same vendor
    private String normalizeVendor(String name) {
        if (name == null) {
            return "";
        }
        return Arrays.stream(name.toLowerCase().replaceAll("[^a-z0-9 ]", " ").split("\\s+"))
                .filter(w -> !w.isEmpty() && !COMPANY_WORDS.contains(w))
                .collect(Collectors.joining(" "));
    }

    // "INV-2026-001" and "inv 2026 001" count as the same number
    private String normalizeNumber(String number) {
        return number == null ? "" : number.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }
}
