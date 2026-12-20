package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.exception.AiExtractionException;
import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.model.InvoiceItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


@Service
public class AiExtractionService {

    private static final Logger log = LoggerFactory.getLogger(AiExtractionService.class);
    private static final int MAX_PROMPT_CHARS = 6000;
    private static final int MAX_ITEMS = 100;
    private static final Pattern NUMBER = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)");
    private static final Set<String> NOT_A_REFERENCE = Set.of(
            "invoice", "tax invoice", "number", "no", "date", "n/a", "na", "none", "null", "unknown", "bill", "receipt");
    private static final Set<String> NOT_A_VENDOR = Set.of(
            "invoice", "tax invoice", "bill", "receipt", "vendor", "supplier", "company", "customer", "unknown");

    private static final String SYSTEM_PROMPT =
            "You are a careful data-entry assistant for a city council accounts team. "
            + "You read the text of one supplier invoice and return its data as JSON. "
            + "Never guess. If a value is not clearly written in the text, use null.";

    private static final String PROMPT_HEAD = """
            Extract these fields from the invoice text below. Reply with one JSON object only, using exactly these keys:
            {"vendorName": string or null, "vendorAddress": string or null, "invoiceNumber": string or null,
             "invoiceDate": "yyyy-MM-dd" or null, "dueDate": "yyyy-MM-dd" or null,
             "purchaseOrderNumber": string or null, "currency": "3-letter code" or null,
             "subtotal": number or null, "tax": number or null, "discount": number or null, "grandTotal": number or null,
             "items": [{"description": string, "quantity": number, "unitPrice": number, "lineTotal": number}]}

            Rules:
            - Copy values exactly as written. Do not calculate, correct or invent anything.
            - Amounts are plain numbers without currency symbols or thousands separators.
            - The vendor is the company that issued the invoice, not the customer.
            - If a value is missing or unclear, use null. Use an empty list for items if none are found.

            INVOICE TEXT:
            <<<
            """;
    private static final String PROMPT_TAIL = "\n>>>";

    private final boolean enabled;
    private final String baseUrl;
    private final String model;
    private final int timeoutSeconds;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final JsonMapper mapper = JsonMapper.builder().build();

    public AiExtractionService(@Value("${app.ai.enabled:true}") boolean enabled,
                               @Value("${app.ai.base-url:http://localhost:11434}") String baseUrl,
                               @Value("${app.ai.model:qwen2.5:1.5b}") String model,
                               @Value("${app.ai.timeout-seconds:120}") int timeoutSeconds) {
        this.enabled = enabled;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String modelName() {
        return model;
    }

    /**
     * Fills the invoice from the AI answer.
     * Returns the names of fields that were removed because they are not written in the invoice text.
     * Throws AiExtractionException if the AI cannot be used; the invoice is then left untouched.
     */
    public List<String> extractInto(Invoice invoice, String rawText) {
        Map<?, ?> data = askModel(rawText);
        try {
            return fill(invoice, data, rawText);
        } catch (RuntimeException e) {
            throw new AiExtractionException("the AI answer could not be used");
        }
    }

    // ------------------------------------------------------------ talking to Ollama

    private Map<?, ?> askModel(String rawText) {
        String text = rawText.length() > MAX_PROMPT_CHARS ? rawText.substring(0, MAX_PROMPT_CHARS) : rawText;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", false);
        body.put("format", "json");
        body.put("keep_alive", "10m");
        body.put("options", Map.of("temperature", 0, "num_ctx", 4096));
        body.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", PROMPT_HEAD + text + PROMPT_TAIL)));

        HttpResponse<String> response;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new AiExtractionException("the AI took longer than " + timeoutSeconds + " seconds");
        } catch (IOException e) {
            throw new AiExtractionException("the AI service is not running at " + baseUrl);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiExtractionException("the AI request was interrupted");
        }

        if (response.statusCode() != 200) {
            log.warn("Ollama returned HTTP {}: {}", response.statusCode(), response.body());
            throw new AiExtractionException("the AI service answered with HTTP " + response.statusCode()
                    + " (is the model '" + model + "' installed?)");
        }

        String content;
        try {
            Map<?, ?> outer = mapper.readValue(response.body(), Map.class);
            content = String.valueOf(((Map<?, ?>) outer.get("message")).get("content"));
        } catch (RuntimeException e) {
            throw new AiExtractionException("the AI service sent an unreadable response");
        }

        try {
            return mapper.readValue(stripFences(content), Map.class);
        } catch (RuntimeException e) {
            log.warn("AI returned invalid JSON: {}", content);
            throw new AiExtractionException("the AI did not return valid JSON");
        }
    }

    private String stripFences(String s) {
        String t = s.trim();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        }
        return t;
    }

    // ------------------------------------------------------------ using the answer

    private List<String> fill(Invoice invoice, Map<?, ?> data, String text) {
        List<String> dropped = new ArrayList<>();
        String textNoCommas = text.replace(",", "");

        invoice.setVendorName(plausibleVendor(groundedText(data.get("vendorName"), text, "vendorName", dropped), dropped));
        invoice.setVendorAddress(groundedText(data.get("vendorAddress"), text, "vendorAddress", dropped));
        invoice.setInvoiceNumber(reference(groundedText(data.get("invoiceNumber"), text, "invoiceNumber", dropped), "invoiceNumber", dropped));
        invoice.setPurchaseOrderNumber(reference(groundedText(data.get("purchaseOrderNumber"), text, "purchaseOrderNumber", dropped), "purchaseOrderNumber", dropped));
        invoice.setCurrency(currency(data.get("currency"), text, dropped));
        invoice.setInvoiceDate(date(data.get("invoiceDate"), "invoiceDate", dropped));
        invoice.setDueDate(date(data.get("dueDate"), "dueDate", dropped));
        invoice.setSubtotal(groundedAmount(data.get("subtotal"), textNoCommas, "subtotal", dropped));
        invoice.setTax(groundedAmount(data.get("tax"), textNoCommas, "tax", dropped));
        invoice.setDiscount(groundedAmount(data.get("discount"), textNoCommas, "discount", dropped));
        invoice.setGrandTotal(groundedAmount(data.get("grandTotal"), textNoCommas, "grandTotal", dropped));

        invoice.getItems().clear();
        if (data.get("items") instanceof List<?> list) {
            for (Object o : list) {
                if (invoice.getItems().size() >= MAX_ITEMS) {
                    break;
                }
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                String description = groundedText(m.get("description"), text, "items.description", dropped);
                BigDecimal quantity = decimal(m.get("quantity"));
                BigDecimal unitPrice = groundedAmount(m.get("unitPrice"), textNoCommas, "items.unitPrice", dropped);
                BigDecimal lineTotal = groundedAmount(m.get("lineTotal"), textNoCommas, "items.lineTotal", dropped);
                if (description == null && quantity == null && unitPrice == null && lineTotal == null) {
                    continue;
                }
                InvoiceItem item = new InvoiceItem();
                item.setInvoice(invoice);
                item.setDescription(description);
                item.setQuantity(quantity);
                item.setUnitPrice(unitPrice);
                item.setLineTotal(lineTotal);
                invoice.getItems().add(item);
            }
        }
        return dropped.stream().distinct().toList();
    }

    // A text value is kept only if it is really written in the invoice.
    private String groundedText(Object value, String text, String field, List<String> dropped) {
        String s = asString(value);
        if (s == null) {
            return null;
        }
        if (normalize(text).contains(normalize(s))) {
            return s;
        }
        dropped.add(field);
        return null;
    }

    // Being written in the invoice is not enough. An invoice or PO number must contain a digit
    // and must not be a heading word such as "INVOICE".
    private String reference(String value, String field, List<String> dropped) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        boolean hasDigit = v.chars().anyMatch(Character::isDigit);
        if (!hasDigit || v.length() > 40 || NOT_A_REFERENCE.contains(v.toLowerCase())) {
            dropped.add(field + " (not a valid number)");
            return null;
        }
        return v;
    }

    private String plausibleVendor(String value, List<String> dropped) {
        if (value == null) {
            return null;
        }
        if (NOT_A_VENDOR.contains(value.trim().toLowerCase())) {
            dropped.add("vendorName (heading word)");
            return null;
        }
        return value;
    }

    // An amount is kept only if the same number is written in the invoice.
    private BigDecimal groundedAmount(Object value, String textNoCommas, String field, List<String> dropped) {
        BigDecimal amount = decimal(value);
        if (amount == null) {
            return null;
        }
        List<String> forms = List.of(amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(),
                amount.stripTrailingZeros().toPlainString());
        for (String form : forms) {
            if (Pattern.compile("(?<![\\d.])" + Pattern.quote(form) + "(?!\\d|\\.\\d)").matcher(textNoCommas).find()) {
                return amount;
            }
        }
        dropped.add(field);
        return null;
    }

    private String currency(Object value, String text, List<String> dropped) {
        String s = asString(value);
        if (s == null) {
            return null;
        }
        String code = s.trim().toUpperCase();
        if (code.matches("[A-Z]{3}") && text.toUpperCase().contains(code)) {
            return code;
        }
        dropped.add("currency");
        return null;
    }

    private LocalDate date(Object value, String field, List<String> dropped) {
        String s = asString(value);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            dropped.add(field);
            return null;
        }
    }

    private String asString(Object v) {
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || s.equalsIgnoreCase("null") || s.equalsIgnoreCase("n/a") || s.equalsIgnoreCase("none")) {
            return null;
        }
        return s;
    }

    private BigDecimal decimal(Object v) {
        String s = asString(v);
        if (s == null) {
            return null;
        }
        Matcher m = NUMBER.matcher(s);
        if (!m.find()) {
            return null;
        }
        try {
            return new BigDecimal(m.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String normalize(String s) {
        return s.toLowerCase().replaceAll("\\s+", " ").trim();
    }
}
