package com.company.tai.expense.repository;

import com.company.tai.expense.entity.Expense;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long>, JpaSpecificationExecutor<Expense> {

    // Totals per category for RECORDED expenses in the period: [accountId, code, name, total, count].
    @Query("""
            SELECT e.category.id, e.category.code, e.category.name, SUM(e.amount - e.vatAmount), COUNT(e)
            FROM Expense e
            WHERE e.status = com.company.tai.expense.entity.ExpenseStatus.RECORDED
              AND e.expenseDate >= :from AND e.expenseDate <= :to
            GROUP BY e.category.id, e.category.code, e.category.name
            ORDER BY SUM(e.amount - e.vatAmount) DESC
            """)
    List<Object[]> totalsByCategory(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
            SELECT e.dueDate FROM Expense e
            WHERE e.recurringExpense.id = :id AND e.status = com.company.tai.expense.entity.ExpenseStatus.RECORDED
              AND e.dueDate BETWEEN :from AND :to
            """)
    List<LocalDate> recordedDueDates(@Param("id") Long id, @Param("from") LocalDate from, @Param("to") LocalDate to);

    Optional<Expense> findFirstByRecurringExpenseIdAndDueDateAndStatus(Long id, LocalDate dueDate, com.company.tai.expense.entity.ExpenseStatus status);

    Optional<Expense> findFirstByRecurringExpenseIdAndStatusOrderByDueDateDescIdDesc(Long id, com.company.tai.expense.entity.ExpenseStatus status);

    // Recorded expenses since a date, newest first — for the dropdown suggestions.
    @Query("SELECT e FROM Expense e WHERE e.status = com.company.tai.expense.entity.ExpenseStatus.RECORDED "
            + "AND e.expenseDate >= :since ORDER BY e.expenseDate DESC, e.id DESC")
    List<Expense> findRecordedSince(@Param("since") LocalDate since);

    @Query("SELECT u FROM User u WHERE u.id IN (SELECT e.createdBy.id FROM Expense e) ORDER BY u.fullName")
    List<com.company.tai.user.entity.User> findRecorders();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Expense e WHERE e.id = :id")
    Optional<Expense> findByIdForUpdate(@Param("id") Long id);
}
