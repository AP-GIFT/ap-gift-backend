package com.apgift.finance.expense;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseHistoryRepository extends JpaRepository<ExpenseHistory, Long> {

    List<ExpenseHistory> findByExpenseIdOrderByCreatedAtAscIdAsc(Long expenseId);
}
