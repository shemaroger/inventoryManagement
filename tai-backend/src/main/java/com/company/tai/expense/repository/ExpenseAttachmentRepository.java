package com.company.tai.expense.repository;

import com.company.tai.expense.entity.ExpenseAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ExpenseAttachmentRepository extends JpaRepository<ExpenseAttachment, Long> {

    List<ExpenseAttachment> findByExpenseIdOrderByIdAsc(Long expenseId);

    long countByExpenseId(Long expenseId);

    // expenseId -> number of receipts, for a page of expenses in one query.
    @Query("SELECT a.expense.id, COUNT(a) FROM ExpenseAttachment a WHERE a.expense.id IN :ids GROUP BY a.expense.id")
    List<Object[]> countByExpenseIds(@Param("ids") Collection<Long> ids);
}
