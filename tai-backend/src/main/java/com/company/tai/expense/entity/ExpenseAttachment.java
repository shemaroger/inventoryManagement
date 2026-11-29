package com.company.tai.expense.entity;

import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

// A receipt or invoice photo/PDF kept as proof of an expense. The file is on disk under
// app.upload.receipts-path as storageName (random, so names can't be guessed or collide).
@Entity
@Table(name = "expense_attachments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ExpenseAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "expense_id")
    private Expense expense;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "storage_name", nullable = false, unique = true)
    private String storageName;

    @ManyToOne
    @JoinColumn(name = "uploaded_by")
    private User uploadedBy;

    @Column(name = "uploaded_at", nullable = false)
    @Builder.Default
    private Instant uploadedAt = Instant.now();
}
