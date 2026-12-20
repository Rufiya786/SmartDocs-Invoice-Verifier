package com.rufiya.invoiceverifier.controller;

import com.rufiya.invoiceverifier.dto.AuditEntryDto;
import com.rufiya.invoiceverifier.dto.DuplicateResult;
import com.rufiya.invoiceverifier.dto.InvoiceDetailDto;
import com.rufiya.invoiceverifier.dto.InvoiceExportDto;
import com.rufiya.invoiceverifier.dto.InvoiceSummaryDto;
import com.rufiya.invoiceverifier.dto.InvoiceUpdateRequest;
import com.rufiya.invoiceverifier.dto.ReviewRequest;
import com.rufiya.invoiceverifier.dto.ValidationResult;
import com.rufiya.invoiceverifier.service.InvoiceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;

    public InvoiceController(InvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<InvoiceSummaryDto> upload(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invoiceService.upload(file));
    }

    @GetMapping
    public List<InvoiceSummaryDto> list() {
        return invoiceService.listAll();
    }

    @GetMapping("/{id}")
    public InvoiceDetailDto getOne(@PathVariable Long id) {
        return invoiceService.getDetail(id);
    }

    @GetMapping("/{id}/validation")
    public ValidationResult validation(@PathVariable Long id) {
        return invoiceService.getValidation(id);
    }

    @GetMapping("/{id}/duplicates")
    public DuplicateResult duplicates(@PathVariable Long id) {
        return invoiceService.getDuplicates(id);
    }

    @GetMapping("/{id}/history")
    public List<AuditEntryDto> history(@PathVariable Long id) {
        return invoiceService.getHistory(id);
    }

    @PutMapping("/{id}")
    public InvoiceDetailDto update(@PathVariable Long id, @Valid @RequestBody InvoiceUpdateRequest request) {
        return invoiceService.update(id, request);
    }

    @PostMapping("/{id}/review")
    public InvoiceDetailDto review(@PathVariable Long id, @Valid @RequestBody ReviewRequest request) {
        return invoiceService.review(id, request);
    }

    @GetMapping("/{id}/export")
    public ResponseEntity<InvoiceExportDto> export(@PathVariable Long id) {
        InvoiceExportDto body = invoiceService.export(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"invoice-" + id + ".json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }
}
