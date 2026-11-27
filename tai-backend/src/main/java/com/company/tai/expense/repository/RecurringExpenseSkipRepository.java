package com.company.tai.expense.repository;

import com.company.tai.expense.entity.RecurringExpenseSkip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RecurringExpenseSkipRepository extends JpaRepository<RecurringExpenseSkip, Long> {

    @Query("SELECT s.dueDate FROM RecurringExpenseSkip s WHERE s.recurringExpense.id = :id AND s.dueDate BETWEEN :from AND :to")
    List<LocalDate> skippedDates(@Param("id") Long id, @Param("from") LocalDate from, @Param("to") LocalDate to);

    Optional<RecurringExpenseSkip> findByRecurringExpenseIdAndDueDate(Long id, LocalDate dueDate);
}
