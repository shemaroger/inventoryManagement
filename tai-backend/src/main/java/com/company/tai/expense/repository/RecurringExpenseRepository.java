package com.company.tai.expense.repository;

import com.company.tai.expense.entity.RecurringExpense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecurringExpenseRepository extends JpaRepository<RecurringExpense, Long> {
    List<RecurringExpense> findAllByOrderByActiveDescNameAsc();

    List<RecurringExpense> findByActiveTrue();
}
