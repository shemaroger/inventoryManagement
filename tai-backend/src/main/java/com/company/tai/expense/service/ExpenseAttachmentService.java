package com.company.tai.expense.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.expense.dto.ExpenseAttachmentDto;
import com.company.tai.expense.entity.Expense;
import com.company.tai.expense.entity.ExpenseAttachment;
import com.company.tai.expense.entity.ExpenseStatus;
import com.company.tai.expense.repository.ExpenseAttachmentRepository;
import com.company.tai.expense.repository.ExpenseRepository;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

// Receipts and invoices attached to expenses: photos (taken on a phone) or PDFs.
@Service
public class ExpenseAttachmentService {

    public static final int MAX_PER_EXPENSE = 10;
    public static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;
    // What the browser says the file is, and the extension it is stored under.
    private static final Map<String, String> ALLOWED = Map.of(
            "image/jpeg", ".jpg", "image/png", ".png", "image/webp", ".webp",
            "image/heic", ".heic", "image/heif", ".heif", "application/pdf", ".pdf");

    private final ExpenseRepository expenseRepository;
    private final ExpenseAttachmentRepository attachmentRepository;
    private final UserRepository userRepository;
    private final Path basePath;

    public ExpenseAttachmentService(ExpenseRepository expenseRepository, ExpenseAttachmentRepository attachmentRepository,
                                    UserRepository userRepository, @Value("${app.upload.receipts-path}") String basePath) {
        this.expenseRepository = expenseRepository;
        this.attachmentRepository = attachmentRepository;
        this.userRepository = userRepository;
        this.basePath = Path.of(basePath).toAbsolutePath().normalize();
    }

    @Transactional(readOnly = true)
    public List<ExpenseAttachmentDto> list(Long expenseId) {
        findExpense(expenseId);
        return attachmentRepository.findByExpenseIdOrderByIdAsc(expenseId).stream().map(ExpenseAttachmentService::toDto).toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> counts(Collection<Long> expenseIds) {
        if (expenseIds.isEmpty()) return Map.of();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : attachmentRepository.countByExpenseIds(expenseIds)) counts.put((Long) row[0], ((Number) row[1]).longValue());
        return counts;
    }

    @Transactional
    public List<ExpenseAttachmentDto> upload(Long expenseId, List<MultipartFile> files) {
        Expense expense = findExpense(expenseId);
        if (expense.getStatus() == ExpenseStatus.VOIDED) {
            throw new BusinessRuleException(expense.getExpenseNumber() + " is voided — receipts can't be added to it");
        }
        List<MultipartFile> given = files == null ? List.of() : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (given.isEmpty()) throw new BusinessRuleException("Choose at least one file");
        long existing = attachmentRepository.countByExpenseId(expenseId);
        if (existing + given.size() > MAX_PER_EXPENSE) {
            throw new BusinessRuleException("An expense can have at most " + MAX_PER_EXPENSE + " receipts (it has " + existing + ")");
        }
        User by = currentUser();
        List<Path> written = new ArrayList<>();
        // If the database part fails, the files just written are removed again.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) written.forEach(ExpenseAttachmentService::deleteQuietly);
                }
            });
        }
        List<ExpenseAttachmentDto> saved = new ArrayList<>();
        for (MultipartFile file : given) {
            String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
            String extension = ALLOWED.get(type);
            String name = cleanName(file.getOriginalFilename());
            if (extension == null) {
                throw new BusinessRuleException(name + ": only photos (JPG, PNG, WEBP, HEIC) and PDF files can be attached");
            }
            if (file.getSize() > MAX_SIZE_BYTES) {
                throw new BusinessRuleException(name + " is larger than 10 MB");
            }
            String storageName = UUID.randomUUID() + extension;
            Path target = basePath.resolve(storageName);
            try (InputStream in = file.getInputStream()) {
                Files.createDirectories(basePath);
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                written.add(target);
            } catch (IOException e) {
                throw new IllegalStateException("Could not save the receipt " + name, e);
            }
            saved.add(toDto(attachmentRepository.save(ExpenseAttachment.builder()
                    .expense(expense).fileName(name).contentType(type).sizeBytes(file.getSize())
                    .storageName(storageName).uploadedBy(by).build())));
        }
        return saved;
    }

    public record StoredFile(Resource resource, String fileName, String contentType) {}

    @Transactional(readOnly = true)
    public StoredFile load(Long expenseId, Long attachmentId) {
        ExpenseAttachment a = findAttachment(expenseId, attachmentId);
        Path path = basePath.resolve(a.getStorageName()).normalize();
        if (!path.startsWith(basePath) || !Files.exists(path)) {
            throw new ResourceNotFoundException("The file for " + a.getFileName() + " is missing on the server");
        }
        return new StoredFile(new FileSystemResource(path), a.getFileName(), a.getContentType());
    }

    @Transactional
    public void delete(Long expenseId, Long attachmentId) {
        ExpenseAttachment a = findAttachment(expenseId, attachmentId);
        if (a.getExpense().getStatus() == ExpenseStatus.VOIDED) {
            throw new BusinessRuleException("Receipts on a voided expense are kept as they were");
        }
        attachmentRepository.delete(a);
        Path path = basePath.resolve(a.getStorageName()).normalize();
        // The file goes only once the row is gone for good.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteQuietly(path);
                }
            });
        } else {
            deleteQuietly(path);
        }
    }

    private ExpenseAttachment findAttachment(Long expenseId, Long attachmentId) {
        return attachmentRepository.findById(attachmentId)
                .filter(a -> a.getExpense().getId().equals(expenseId))
                .orElseThrow(() -> new ResourceNotFoundException("Receipt " + attachmentId + " not found on expense " + expenseId));
    }

    private Expense findExpense(Long id) {
        return expenseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Expense not found with id: " + id));
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }

    // Just the file's own name, without any folder part, at most 255 characters.
    static String cleanName(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"]", "").trim();
        if (name.isEmpty()) name = "receipt";
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A leftover file does no harm; the row that pointed at it is gone.
        }
    }

    static ExpenseAttachmentDto toDto(ExpenseAttachment a) {
        return new ExpenseAttachmentDto(a.getId(), a.getFileName(), a.getContentType(), a.getSizeBytes(),
                a.getUploadedBy() != null ? a.getUploadedBy().getFullName() : null, a.getUploadedAt());
    }
}
