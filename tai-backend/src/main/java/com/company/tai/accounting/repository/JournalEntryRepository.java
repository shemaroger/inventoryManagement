package com.company.tai.accounting.repository;

import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.entity.JournalSourceType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    // The casts tell Postgres the parameter types; with a bare ":startDate IS NULL" it can't work
    // them out and the date filter fails ("could not determine data type of parameter").
    @Query("SELECT DISTINCT je FROM JournalEntry je LEFT JOIN je.lines l WHERE " +
           "(:accountId IS NULL OR l.account.id = :accountId) AND " +
           "(:sourceType IS NULL OR je.sourceType = :sourceType) AND " +
           "(CAST(:startDate AS LocalDate) IS NULL OR je.entryDate >= :startDate) AND " +
           "(CAST(:endDate AS LocalDate) IS NULL OR je.entryDate <= :endDate) AND " +
           "(:search IS NULL OR LOWER(je.description) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR LOWER(je.reference) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "ORDER BY je.entryDate DESC, je.id DESC")
    Page<JournalEntry> search(@Param("accountId") Long accountId,
                               @Param("sourceType") JournalSourceType sourceType,
                               @Param("startDate") LocalDate startDate,
                               @Param("endDate") LocalDate endDate,
                               @Param("search") String search,
                               Pageable pageable);

    // Idempotency guard for period-end closing — reference is a distinctive, deterministic
    // string per period ("Period close YYYY-MM-DD to YYYY-MM-DD"), so re-running the scheduled
    // job (or a manual backfill) for an already-closed period is a no-op rather than a duplicate.
    boolean existsByReference(String reference);

    long countByReferenceIn(java.util.Collection<String> references);

    Optional<JournalEntry> findFirstByReference(String reference);

    Optional<JournalEntry> findByReversesEntryId(Long reversesEntryId);

    // Date of the most recent period-close entry: nothing may be posted on or before it by a reversal.
    @Query("SELECT MAX(je.entryDate) FROM JournalEntry je WHERE je.sourceType = com.company.tai.accounting.entity.JournalSourceType.CLOSING")
    Optional<LocalDate> findLatestClosingDate();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT je FROM JournalEntry je WHERE je.id = :id")
    Optional<JournalEntry> findByIdForUpdate(@Param("id") Long id);
}
