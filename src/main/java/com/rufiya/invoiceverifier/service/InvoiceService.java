package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.dto.AuditEntryDto;
import com.rufiya.invoiceverifier.dto.DashboardDto;
import com.rufiya.invoiceverifier.dto.DuplicateResult;
import com.rufiya.invoiceverifier.dto.InvoiceDetailDto;
import com.rufiya.invoiceverifier.dto.InvoiceExportDto;
import com.rufiya.invoiceverifier.dto.InvoiceItemDto;
import com.rufiya.invoiceverifier.dto.InvoiceSummaryDto;
import com.rufiya.invoiceverifier.dto.InvoiceUpdateRequest;
import com.rufiya.invoiceverifier.dto.ReviewRequest;
import com.rufiya.invoiceverifier.dto.ValidationResult;
import com.rufiya.invoiceverifier.exception.AiExtractionException;
import com.rufiya.invoiceverifier.exception.InvalidFileException;
import com.rufiya.invoiceverifier.exception.InvalidRequestException;
import com.rufiya.invoiceverifier.exception.ResourceNotFoundException;
import com.rufiya.invoiceverifier.model.AuditEntry;
import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.model.InvoiceItem;
import com.rufiya.invoiceverifier.model.InvoiceStatus;
import com.rufiya.invoiceverifier.model.ReviewDecision;
import com.rufiya.invoiceverifier.repository.AuditEntryRepository;
import com.rufiya.invoiceverifier.repository.InvoiceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;
    private static final int MAX_RAW_TEXT = 100000;
    private static final int MAX_AUDIT_TEXT = 2000;

    private final InvoiceRepository invoiceRepository;
    private final AuditEntryRepository auditEntryRepository;
    private final PdfProcessingService pdfProcessingService;
    private final RuleBasedExtractionService extractionService;
    private final AiExtractionService aiService;
    private final InvoiceValidationService validationService;
    private final DuplicateDetectionService duplicateService;
    private final Path uploadDir;

    public InvoiceService(InvoiceRepository invoiceRepository,
                          AuditEntryRepository auditEntryRepository,
                          PdfProcessingService pdfProcessingService,
                          RuleBasedExtractionService extractionService,
                          AiExtractionService aiService,
                          InvoiceValidationService validationService,
                          DuplicateDetectionService duplicateService,
                          @Value("${app.upload-dir:uploads}") String uploadDir) {
        this.invoiceRepository = invoiceRepository;
        this.auditEntryRepository = auditEntryRepository;
        this.pdfProcessingService = pdfProcessingService;
        this.extractionService = extractionService;
        this.aiService = aiService;
        this.validationService = validationService;
        this.duplicateService = duplicateService;
        this.uploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    // ---------------------------------------------------------------- upload

    @Transactional
    public InvoiceSummaryDto upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidFileException("The uploaded file is empty.");
        }
        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new InvalidFileException("File is too large. Maximum allowed size is 10 MB.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new InvalidFileException("The uploaded file could not be read.");
        }

        // We check the real content (first bytes), not just the file name.
        String type = detectType(bytes);
        if (type == null) {
            throw new InvalidFileException(
                    "Unsupported or invalid file. Only real PDF, JPG and PNG files are allowed.");
        }

        String originalName = file.getOriginalFilename() == null
                ? "unknown" : StringUtils.cleanPath(file.getOriginalFilename());
        String extension = type.equals("PDF") ? ".pdf" : type.equals("PNG") ? ".png" : ".jpg";
        String storedName = UUID.randomUUID() + extension;

        try {
            Files.createDirectories(uploadDir);
            Files.write(uploadDir.resolve(storedName), bytes);
        } catch (IOException e) {
            throw new IllegalStateException("Could not save the uploaded file.", e);
        }

        Invoice invoice = new Invoice();
        invoice.setOriginalFileName(originalName);
        invoice.setContentType(type);
        invoice.setStoredFileName(storedName);
        invoice.setUploadedAt(LocalDateTime.now());
        invoice.setStatus(InvoiceStatus.PROCESSING);
        invoice = invoiceRepository.save(invoice);

        if (type.equals("PDF")) {
            processPdf(invoice, bytes);
        } else {
            markFailed(invoice, "Image files need OCR, which is not enabled yet.");
        }
        invoice = invoiceRepository.save(invoice);

        saveAudit(invoice.getId(), "UPLOADED", null, null, originalName);
        return toSummary(invoice);
    }

    private void processPdf(Invoice invoice, byte[] bytes) {
        try {
            String text = pdfProcessingService.extractText(bytes);
            if (text == null || text.isBlank()) {
                markFailed(invoice,
                        "No readable text found. This may be a scanned PDF; OCR is needed.");
                return;
            }
            if (text.length() > MAX_RAW_TEXT) {
                text = text.substring(0, MAX_RAW_TEXT);
            }
            invoice.setRawText(text);
            runExtraction(invoice, text);

            // A real invoice has an invoice number or a total. Without both, it is treated as
            // "not recognised as an invoice" and the clerk enters the details by hand.
            boolean looksLikeInvoice = invoice.getInvoiceNumber() != null
                    || invoice.getGrandTotal() != null;
            if (!looksLikeInvoice) {
                markFailed(invoice, "The text was read, but it does not look like an invoice "
                        + "(no invoice number or total found).");
                return;
            }
            recomputeStatus(invoice);
        } catch (InvalidFileException e) {
            markFailed(invoice, e.getMessage());
        }
    }

    // AI first (local Ollama model). If the AI cannot be used, the rule-based reader takes over,
    // and the invoice says honestly which one was used.
    private void runExtraction(Invoice invoice, String text) {
        if (aiService.isEnabled()) {
            try {
                List<String> dropped = aiService.extractInto(invoice, text);
                invoice.setExtractionMethod("AI_OLLAMA:" + aiService.modelName());
                String note = "Read by AI model " + aiService.modelName() + ".";
                if (!dropped.isEmpty()) {
                    note += " Removed because they are not written in the invoice: " + String.join(", ", dropped) + ".";
                }
                saveAudit(invoice.getId(), "EXTRACTED", "method", null, note);
                return;
            } catch (AiExtractionException e) {
                extractionService.extractInto(invoice, text);
                invoice.setExtractionMethod("RULE_BASED_FALLBACK");
                saveAudit(invoice.getId(), "EXTRACTED", "method", null,
                        "AI was not used (" + e.getMessage() + "). The rule-based reader was used instead.");
                return;
            }
        }
        extractionService.extractInto(invoice, text);
        invoice.setExtractionMethod("RULE_BASED_PDF_TEXT");
        saveAudit(invoice.getId(), "EXTRACTED", "method", null, "AI is switched off. The rule-based reader was used.");
    }

    // Status is decided by the data only. The system NEVER approves or pays an invoice.
    private void recomputeStatus(Invoice invoice) {
        ValidationResult validation = validationService.validate(invoice);
        InvoiceStatus status = validationService.statusFor(validation);
        DuplicateResult duplicates = duplicateService.findDuplicates(invoice);
        if (duplicates.possibleDuplicate()) {
            status = InvoiceStatus.DUPLICATE_WARNING;
        }
        invoice.setStatus(status);
    }

    private void markFailed(Invoice invoice, String reason) {
        invoice.setStatus(InvoiceStatus.EXTRACTION_FAILED);
        invoice.setFailureReason(reason);
    }

    // ----------------------------------------------------------------- reads

    public List<InvoiceSummaryDto> listAll() {
        return invoiceRepository.findAll(Sort.by(Sort.Direction.DESC, "uploadedAt"))
                .stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public InvoiceDetailDto getDetail(Long id) {
        return toDetail(findInvoice(id));
    }

    @Transactional(readOnly = true)
    public ValidationResult getValidation(Long id) {
        return validationService.validate(findInvoice(id));
    }

    @Transactional(readOnly = true)
    public DuplicateResult getDuplicates(Long id) {
        return duplicateService.findDuplicates(findInvoice(id));
    }

    @Transactional(readOnly = true)
    public List<AuditEntryDto> getHistory(Long id) {
        findInvoice(id);
        return loadHistory(id);
    }

    @Transactional(readOnly = true)
    public InvoiceExportDto export(Long id) {
        Invoice invoice = findInvoice(id);
        return new InvoiceExportDto(
                LocalDateTime.now(),
                "Exported from SmartDocs. This system never approves or pays invoices; "
                        + "review decisions are recorded by a human clerk.",
                toDetail(invoice),
                validationService.validate(invoice),
                duplicateService.findDuplicates(invoice),
                loadHistory(id));
    }

    public DashboardDto getDashboard() {
        return new DashboardDto(
                invoiceRepository.count(),
                invoiceRepository.countByStatus(InvoiceStatus.READY_FOR_REVIEW),
                invoiceRepository.countByStatus(InvoiceStatus.NEEDS_REVIEW),
                invoiceRepository.countByStatus(InvoiceStatus.DUPLICATE_WARNING),
                invoiceRepository.countByStatus(InvoiceStatus.VALIDATION_FAILED),
                invoiceRepository.countByStatus(InvoiceStatus.EXTRACTION_FAILED),
                invoiceRepository.countByStatus(InvoiceStatus.PROCESSING),
                invoiceRepository.countByReviewDecisionIsNotNull());
    }

    // ---------------------------------------------------------------- edits

    // PUT replaces the editable fields. Every change is written to the history.
    @Transactional
    public InvoiceDetailDto update(Long id, InvoiceUpdateRequest req) {
        Invoice inv = findInvoice(id);
        InvoiceStatus oldStatus = inv.getStatus();

        String vendorName = clean(req.vendorName());
        track(id, "vendorName", inv.getVendorName(), vendorName);
        inv.setVendorName(vendorName);

        String vendorAddress = clean(req.vendorAddress());
        track(id, "vendorAddress", inv.getVendorAddress(), vendorAddress);
        inv.setVendorAddress(vendorAddress);

        String invoiceNumber = clean(req.invoiceNumber());
        track(id, "invoiceNumber", inv.getInvoiceNumber(), invoiceNumber);
        inv.setInvoiceNumber(invoiceNumber);

        track(id, "invoiceDate", inv.getInvoiceDate(), req.invoiceDate());
        inv.setInvoiceDate(req.invoiceDate());

        track(id, "dueDate", inv.getDueDate(), req.dueDate());
        inv.setDueDate(req.dueDate());

        String po = clean(req.purchaseOrderNumber());
        track(id, "purchaseOrderNumber", inv.getPurchaseOrderNumber(), po);
        inv.setPurchaseOrderNumber(po);

        String currency = clean(req.currency());
        currency = currency == null ? null : currency.toUpperCase();
        track(id, "currency", inv.getCurrency(), currency);
        inv.setCurrency(currency);

        track(id, "subtotal", inv.getSubtotal(), req.subtotal());
        inv.setSubtotal(req.subtotal());

        track(id, "tax", inv.getTax(), req.tax());
        inv.setTax(req.tax());

        track(id, "discount", inv.getDiscount(), req.discount());
        inv.setDiscount(req.discount());

        track(id, "grandTotal", inv.getGrandTotal(), req.grandTotal());
        inv.setGrandTotal(req.grandTotal());

        // items == null means "leave the line items as they are"
        if (req.items() != null) {
            String before = itemsSummary(inv.getItems());
            inv.getItems().clear();
            for (InvoiceUpdateRequest.ItemRequest r : req.items()) {
                InvoiceItem item = new InvoiceItem();
                item.setInvoice(inv);
                item.setDescription(clean(r.description()));
                item.setQuantity(r.quantity());
                item.setUnitPrice(r.unitPrice());
                item.setLineTotal(r.lineTotal());
                inv.getItems().add(item);
            }
            track(id, "items", before, itemsSummary(inv.getItems()));
        }

        recomputeStatus(inv);
        track(id, "status", oldStatus, inv.getStatus());
        invoiceRepository.save(inv);
        return toDetail(inv);
    }

    // Records the clerk's decision. It does NOT approve or pay anything.
    @Transactional
    public InvoiceDetailDto review(Long id, ReviewRequest req) {
        Invoice inv = findInvoice(id);
        String notes = clean(req.notes());
        boolean needsNotes = req.decision() == ReviewDecision.REJECTED
                || req.decision() == ReviewDecision.ESCALATED;
        if (needsNotes && notes == null) {
            throw new InvalidRequestException(
                    "Review notes are required when rejecting or escalating an invoice.");
        }
        inv.setReviewDecision(req.decision());
        inv.setReviewNotes(notes);
        inv.setReviewedAt(LocalDateTime.now());
        invoiceRepository.save(inv);

        String record = req.decision().name() + (notes == null ? "" : " - " + notes);
        saveAudit(id, "REVIEWED", "reviewDecision", null, record);
        return toDetail(inv);
    }

    // --------------------------------------------------------------- helpers

    private Invoice findInvoice(Long id) {
        return invoiceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice " + id + " was not found."));
    }

    private List<AuditEntryDto> loadHistory(Long id) {
        return auditEntryRepository.findByInvoiceIdOrderByChangedAtAsc(id).stream()
                .map(a -> new AuditEntryDto(a.getId(), a.getAction(), a.getFieldName(),
                        a.getOldValue(), a.getNewValue(), a.getChangedAt()))
                .toList();
    }

    private void track(Long invoiceId, String field, Object oldValue, Object newValue) {
        if (sameValue(oldValue, newValue)) {
            return;
        }
        saveAudit(invoiceId, "FIELD_EDITED", field,
                oldValue == null ? null : oldValue.toString(),
                newValue == null ? null : newValue.toString());
    }

    private boolean sameValue(Object a, Object b) {
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) {
            return x.compareTo(y) == 0;
        }
        return Objects.equals(a, b);
    }

    private void saveAudit(Long invoiceId, String action, String field, String oldValue, String newValue) {
        AuditEntry entry = new AuditEntry();
        entry.setInvoiceId(invoiceId);
        entry.setAction(action);
        entry.setFieldName(field);
        entry.setOldValue(truncate(oldValue));
        entry.setNewValue(truncate(newValue));
        entry.setChangedAt(LocalDateTime.now());
        auditEntryRepository.save(entry);
    }

    private String truncate(String s) {
        if (s == null || s.length() <= MAX_AUDIT_TEXT) {
            return s;
        }
        return s.substring(0, MAX_AUDIT_TEXT);
    }

    private String clean(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private String itemsSummary(List<InvoiceItem> items) {
        if (items.isEmpty()) {
            return "(none)";
        }
        return items.stream()
                .map(i -> i.getDescription() + " | qty " + num(i.getQuantity())
                        + " | unit " + num(i.getUnitPrice()) + " | total " + num(i.getLineTotal()))
                .collect(Collectors.joining("; "));
    }

    private String num(BigDecimal v) {
        return v == null ? "-" : v.stripTrailingZeros().toPlainString();
    }

    private String detectType(byte[] b) {
        if (b.length >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') {
            return "PDF";
        }
        if (b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "PNG";
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "JPG";
        }
        return null;
    }

    private InvoiceSummaryDto toSummary(Invoice i) {
        return new InvoiceSummaryDto(i.getId(), i.getOriginalFileName(), i.getContentType(),
                i.getStatus(), i.getExtractionMethod(), i.getFailureReason(), i.getUploadedAt(),
                i.getVendorName(), i.getInvoiceNumber(), i.getGrandTotal(), i.getCurrency(),
                i.getReviewDecision());
    }

    private InvoiceDetailDto toDetail(Invoice i) {
        List<InvoiceItemDto> items = i.getItems().stream()
                .map(it -> new InvoiceItemDto(it.getId(), it.getDescription(), it.getQuantity(),
                        it.getUnitPrice(), it.getLineTotal()))
                .toList();
        return new InvoiceDetailDto(i.getId(), i.getOriginalFileName(), i.getContentType(),
                i.getStatus(), i.getExtractionMethod(), i.getFailureReason(), i.getUploadedAt(),
                i.getVendorName(), i.getVendorAddress(), i.getInvoiceNumber(), i.getInvoiceDate(),
                i.getDueDate(), i.getPurchaseOrderNumber(), i.getCurrency(), i.getSubtotal(),
                i.getTax(), i.getDiscount(), i.getGrandTotal(), items, i.getReviewDecision(),
                i.getReviewNotes(), i.getReviewedAt());
    }
}
