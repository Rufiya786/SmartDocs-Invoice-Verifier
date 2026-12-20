package com.rufiya.invoiceverifier.controller;

import com.rufiya.invoiceverifier.dto.DashboardDto;
import com.rufiya.invoiceverifier.service.InvoiceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final InvoiceService invoiceService;

    public DashboardController(InvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    @GetMapping
    public DashboardDto dashboard() {
        return invoiceService.getDashboard();
    }
}
