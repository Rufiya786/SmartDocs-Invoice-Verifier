package com.rufiya.invoiceverifier.repository;

import com.rufiya.invoiceverifier.model.Invoice;
import com.rufiya.invoiceverifier.model.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    long countByStatus(InvoiceStatus status);

    long countByReviewDecisionIsNotNull();
}
