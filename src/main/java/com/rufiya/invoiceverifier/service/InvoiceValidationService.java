package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.dto.ValidationIssue;
import com.rufiya.invoiceverifier.dto.ValidationResult;
import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.model.InvoiceItem;
import com.rufiya.invoiceverifier.model.InvoiceStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the extracted values. It only REPORTS problems. It never changes amounts.
 */
@Service
public class InvoiceValidationService {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");
    private static final Pattern TAX_RATE = Pattern.compile(
            "(?im)^\\s*(?:tax|gst|vat)[^\\n%:]*?\\(?\\s*(\\d+(?:\\.\\d+)?)\\s*%");

    public ValidationResult validate(Invoice inv) {
        List<ValidationIssue> issues = new ArrayList<>();

        // 1. Required fields (errors) and optional fields (warnings)
        missing(issues, isBlank(inv.getVendorName()), "vendorName", "Vendor name", true);
        missing(issues, isBlank(inv.getInvoiceNumber()), "invoiceNumber", "Invoice number", true);
        missing(issues, inv.getInvoiceDate() == null, "invoiceDate", "Invoice date", true);
        missing(issues, inv.getGrandTotal() == null, "grandTotal", "Grand total", true);
        missing(issues, inv.getDueDate() == null, "dueDate", "Due date", false);
        missing(issues, isBlank(inv.getPurchaseOrderNumber()), "purchaseOrderNumber", "Purchase order number", false);
        missing(issues, isBlank(inv.getCurrency()), "currency", "Currency", false);
        missing(issues, inv.getSubtotal() == null, "subtotal", "Subtotal", false);
        missing(issues, inv.getItems().isEmpty(), "items", "Line items", false);

        // 2. Line items: quantity x unit price = line total
        BigDecimal sumOfLines = BigDecimal.ZERO;
        boolean allLinesKnown = true;
        int n = 0;
        for (InvoiceItem item : inv.getItems()) {
            n++;
            if (item.getLineTotal() == null) {
                allLinesKnown = false;
            } else {
                sumOfLines = sumOfLines.add(item.getLineTotal());
            }
            if (item.getQuantity() != null && item.getUnitPrice() != null && item.getLineTotal() != null) {
                BigDecimal expected = item.getQuantity().multiply(item.getUnitPrice())
                        .setScale(2, RoundingMode.HALF_UP);
                if (differs(expected, item.getLineTotal())) {
                    issues.add(new ValidationIssue("ERROR", "CALCULATION", "items[" + n + "]",
                            "Line " + n + ": " + item.getQuantity().stripTrailingZeros().toPlainString()
                                    + " x " + item.getUnitPrice().stripTrailingZeros().toPlainString() + " = "
                                    + expected.toPlainString() + ", but the invoice shows "
                                    + item.getLineTotal().toPlainString() + "."));
                }
            } else {
                issues.add(new ValidationIssue("WARNING", "MISSING_FIELD", "items[" + n + "]",
                        "Line " + n + " has a missing quantity, unit price or line total."));
            }
        }

        // 3. Subtotal = sum of line totals
        if (!inv.getItems().isEmpty() && allLinesKnown && inv.getSubtotal() != null
                && differs(sumOfLines, inv.getSubtotal())) {
            issues.add(new ValidationIssue("ERROR", "CALCULATION", "subtotal",
                    "Subtotal is " + inv.getSubtotal().toPlainString()
                            + ", but the line items add up to " + sumOfLines.toPlainString() + "."));
        }

        // 4. Tax check, only when a tax rate is written on the invoice
        BigDecimal rate = findTaxRate(inv.getRawText());
        if (rate != null && inv.getSubtotal() != null && inv.getTax() != null) {
            BigDecimal r = rate.divide(BigDecimal.valueOf(100));
            BigDecimal onSubtotal = inv.getSubtotal().multiply(r).setScale(2, RoundingMode.HALF_UP);
            BigDecimal onDiscounted = inv.getSubtotal().subtract(zeroIfNull(inv.getDiscount()))
                    .multiply(r).setScale(2, RoundingMode.HALF_UP);
            if (differs(onSubtotal, inv.getTax()) && differs(onDiscounted, inv.getTax())) {
                issues.add(new ValidationIssue("ERROR", "CALCULATION", "tax",
                        "Tax is " + inv.getTax().toPlainString() + ", but " + rate.toPlainString()
                                + "% should be " + onDiscounted.toPlainString() + " (after discount) or "
                                + onSubtotal.toPlainString() + " (before discount)."));
            }
        }

        // 5. Grand total = subtotal - discount + tax
        if (inv.getGrandTotal() != null && inv.getSubtotal() != null) {
            BigDecimal expected = inv.getSubtotal()
                    .subtract(zeroIfNull(inv.getDiscount()))
                    .add(zeroIfNull(inv.getTax()));
            if (differs(expected, inv.getGrandTotal())) {
                issues.add(new ValidationIssue("ERROR", "CALCULATION", "grandTotal",
                        "Grand total is " + inv.getGrandTotal().toPlainString()
                                + ", but subtotal - discount + tax = " + expected.toPlainString() + "."));
            }
        } else if (inv.getGrandTotal() != null) {
            issues.add(new ValidationIssue("WARNING", "CALCULATION", "grandTotal",
                    "Grand total could not be verified because the subtotal is missing."));
        }

        // 6. Dates
        if (inv.getInvoiceDate() != null && inv.getDueDate() != null
                && inv.getDueDate().isBefore(inv.getInvoiceDate())) {
            issues.add(new ValidationIssue("WARNING", "DATE", "dueDate",
                    "Due date is earlier than the invoice date."));
        }

        long errors = issues.stream().filter(i -> i.severity().equals("ERROR")).count();
        long warnings = issues.size() - errors;
        return new ValidationResult(inv.getId(), errors == 0, (int) errors, (int) warnings, issues);
    }

    /** Wrong calculations -> VALIDATION_FAILED. Missing fields -> NEEDS_REVIEW. Clean -> READY_FOR_REVIEW. */
    public InvoiceStatus statusFor(ValidationResult result) {
        boolean calculationError = result.issues().stream()
                .anyMatch(i -> i.severity().equals("ERROR") && i.type().equals("CALCULATION"));
        if (calculationError) {
            return InvoiceStatus.VALIDATION_FAILED;
        }
        if (!result.issues().isEmpty()) {
            return InvoiceStatus.NEEDS_REVIEW;
        }
        return InvoiceStatus.READY_FOR_REVIEW;
    }

    private void missing(List<ValidationIssue> issues, boolean isMissing, String field,
                         String label, boolean required) {
        if (isMissing) {
            issues.add(new ValidationIssue(required ? "ERROR" : "WARNING", "MISSING_FIELD", field,
                    label + " is missing or could not be read."));
        }
    }

    private BigDecimal findTaxRate(String rawText) {
        if (rawText == null) {
            return null;
        }
        Matcher m = TAX_RATE.matcher(rawText);
        return m.find() ? new BigDecimal(m.group(1)) : null;
    }

    private boolean differs(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(TOLERANCE) > 0;
    }

    private BigDecimal zeroIfNull(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
