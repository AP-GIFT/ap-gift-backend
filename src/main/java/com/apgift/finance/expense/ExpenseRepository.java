package com.apgift.finance.expense;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ExpenseRepository extends JpaRepository<Expense, Long>, JpaSpecificationExecutor<Expense> {

    Optional<Expense> findByIdempotencyKey(String idempotencyKey);

    Optional<Expense> findByReference(String reference);

    List<Expense> findByOrderIdAndStatusOrderByExpenseDateAscIdAsc(Long orderId, Expense.Status status);

    List<Expense> findByOrderIdInAndStatusOrderByExpenseDateAscIdAsc(java.util.Collection<Long> orderIds,
            Expense.Status status);

    List<Expense> findByExpenseDateBetweenAndStatus(LocalDate from, LocalDate to, Expense.Status status);

    long countByCategoryId(Long categoryId);

    @Query("""
            select e from Expense e where e.status = com.apgift.finance.expense.Expense.Status.ACTIVE
            and e.expenseDate = :date and e.amount = :amount and lower(e.payee) = lower(:payee)
            and e.id <> :excludeId
            """)
    List<Expense> possibleDuplicates(LocalDate date, BigDecimal amount, String payee, long excludeId);

    @Query(value = "select nextval('expense_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();
}
