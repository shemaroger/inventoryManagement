package com.company.tai.common.sequence;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues gapless, sequential document numbers (invoices, and later credit notes) from the
 * document_sequences table. MANDATORY propagation is deliberate: the number must be drawn inside
 * the caller's own transaction so that if that transaction rolls back, the counter increment
 * rolls back with it and the number is reused — see V19__sale_invoices.sql. The row lock also
 * serializes concurrent issuers, so two callers can never receive the same number.
 */
@Service
@RequiredArgsConstructor
public class DocumentNumberService {

    public static final String INVOICE = "INVOICE";
    public static final String CREDIT_NOTE = "CREDIT_NOTE";
    public static final String DEBIT_NOTE = "DEBIT_NOTE";
    public static final String STOCK_REQUEST = "STOCK_REQUEST";

    private final DocumentSequenceRepository documentSequenceRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(String sequenceName, String prefix) {
        DocumentSequence sequence = documentSequenceRepository.findForUpdate(sequenceName)
                .orElseThrow(() -> new IllegalStateException("No document sequence configured for " + sequenceName));
        long value = sequence.getNextValue();
        sequence.setNextValue(value + 1);
        return prefix + String.format("%06d", value);
    }
}
