package com.apgift.finance.expense;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ExpenseCategoryRepository extends JpaRepository<ExpenseCategory, Long> {

    List<ExpenseCategory> findAllByOrderByDisplayOrderAscNameAsc();

    @Query("select c from ExpenseCategory c where lower(c.name) = lower(:name)")
    Optional<ExpenseCategory> findByNameIgnoreCase(String name);
}
