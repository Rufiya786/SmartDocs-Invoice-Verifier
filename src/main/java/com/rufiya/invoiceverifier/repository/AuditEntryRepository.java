package com.rufiya.invoiceverifier.repository;

import com.rufiya.invoiceverifier.model.AuditEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, Long> {

    List<AuditEntry> findByInvoiceIdOrderByChangedAtAsc(Long invoiceId);
}
