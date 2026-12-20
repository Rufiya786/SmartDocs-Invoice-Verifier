package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.model.InvoiceItem;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based extraction: finds labelled values (e.g. "Invoice Number: X") in the PDF text.
 * This is NOT AI. If a value is not found, it stays null.
 */
@Service
public class RuleBasedExtractionService {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.MULTILINE;

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("d.M.yyyy"),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));

    private static final Pattern VENDOR = textLabel("(?:vendor(?:\\s*name)?|supplier(?:\\s*name)?|bill\\s*from|from)");
    private static final Pattern ADDRESS = textLabel("(?:vendor\\s*|supplier\\s*)?address");
    private static final Pattern INVOICE_NUMBER = Pattern.compile(
            "^\\s*invoice\\s*(?:no\\.?|number|num|#)\\s*[:\\-]?\\s*(\\S+)", FLAGS);
    private static final Pattern INVOICE_DATE = textLabel("(?:invoice\\s*date|date\\s*of\\s*invoice|date)");
    private static final Pattern DUE_DATE = textLabel("(?:due\\s*date|payment\\s*due)");
    private static final Pattern PO_NUMBER = Pattern.compile(
            "^\\s*(?:po\\s*(?:number|no\\.?|#)|p\\.o\\.\\s*(?:number|no\\.?)?|purchase\\s*order(?:\\s*(?:number|no\\.?))?)"
                    + "\\s*[:\\-]?\\s*(\\S+)", FLAGS);
    private static final Pattern CURRENCY_LABEL = Pattern.compile(
            "^\\s*currency\\s*[:\\-]\\s*([A-Za-z]{3})", FLAGS);

    private static final Pattern SUBTOTAL = amountLabel("sub\\s*total");
    private static final Pattern DISCOUNT = amountLabel("discount");
    private static final Pattern TAX = amountLabel("(?:tax|gst|vat)");
    private static final Pattern GRAND_TOTAL = amountLabel("(?:grand\\s*total|total\\s*due|amount\\s*due|total\\s*amount)");
    private static final Pattern PLAIN_TOTAL = amountLabel("total");

    private static final Pattern NUMBER = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)");
    private static final Pattern LINE_ITEM = Pattern.compile(
            "^\\s*(.+?)\\s+(\\d+(?:\\.\\d+)?)\\s+([\\d,]+(?:\\.\\d+)?)\\s+([\\d,]+(?:\\.\\d+)?)\\s*$");

    private static Pattern textLabel(String label) {
        return Pattern.compile("^\\s*" + label + "\\s*[:\\-]\\s*(.+?)\\s*$", FLAGS);
    }

    private static Pattern amountLabel(String label) {
        return Pattern.compile("^\\s*" + label + "\\s*(?:\\([^)]*\\))?\\s*[:\\-]?\\s*(.*)$", FLAGS);
    }

    public void extractInto(Invoice invoice, String rawText) {
        String text = rawText.replace('\u00A0', ' ');

        invoice.setVendorName(first(VENDOR, text));
        invoice.setVendorAddress(first(ADDRESS, text));
        invoice.setInvoiceNumber(first(INVOICE_NUMBER, text));
        invoice.setInvoiceDate(parseDate(first(INVOICE_DATE, text)));
        invoice.setDueDate(parseDate(first(DUE_DATE, text)));
        invoice.setPurchaseOrderNumber(first(PO_NUMBER, text));
        invoice.setCurrency(findCurrency(text));

        invoice.setSubtotal(parseAmount(first(SUBTOTAL, text)));
        invoice.setDiscount(parseAmount(first(DISCOUNT, text)));
        invoice.setTax(parseAmount(first(TAX, text)));

        String grand = first(GRAND_TOTAL, text);
        if (grand == null) {
            grand = first(PLAIN_TOTAL, text);
        }
        invoice.setGrandTotal(parseAmount(grand));

        extractItems(invoice, text);
    }

    private void extractItems(Invoice invoice, String text) {
        invoice.getItems().clear();
        for (String line : text.split("\\R")) {
            if (line.contains(":")) {
                continue; // label lines like "Subtotal: 100.00" are not line items
            }
            Matcher m = LINE_ITEM.matcher(line);
            if (m.matches()) {
                InvoiceItem item = new InvoiceItem();
                item.setInvoice(invoice);
                item.setDescription(m.group(1).trim());
                item.setQuantity(toNumber(m.group(2)));
                item.setUnitPrice(toNumber(m.group(3)));
                item.setLineTotal(toNumber(m.group(4)));
                invoice.getItems().add(item);
            }
        }
    }

    private String findCurrency(String text) {
        String label = first(CURRENCY_LABEL, text);
        if (label != null) {
            return label.toUpperCase();
        }
        if (text.contains("\u20B9") || text.contains("INR") || text.contains("Rs.")) return "INR";
        if (text.contains("USD") || text.contains("$")) return "USD";
        if (text.contains("EUR") || text.contains("\u20AC")) return "EUR";
        if (text.contains("GBP") || text.contains("\u00A3")) return "GBP";
        return null;
    }

    private String first(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            String value = m.group(1).trim();
            return value.isEmpty() ? null : value;
        }
        return null;
    }

    private LocalDate parseDate(String value) {
        if (value == null) {
            return null;
        }
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(value.trim(), f);
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        return null; // unclear date: do not guess
    }

    private BigDecimal parseAmount(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = NUMBER.matcher(value);
        return m.find() ? toNumber(m.group(1)) : null;
    }

    private BigDecimal toNumber(String s) {
        try {
            return new BigDecimal(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
