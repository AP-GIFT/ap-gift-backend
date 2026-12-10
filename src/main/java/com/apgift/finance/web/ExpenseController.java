package com.apgift.finance.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.finance.expense.ExpenseService;
import com.apgift.finance.expense.ExpenseService.CategoryCommand;
import com.apgift.finance.expense.ExpenseService.CategoryView;
import com.apgift.finance.expense.ExpenseService.ExpenseCommand;
import com.apgift.finance.expense.ExpenseService.ExpenseDetail;
import com.apgift.finance.expense.ExpenseService.ExpensePage;
import com.apgift.finance.web.FinanceDtos.CategoryRequest;
import com.apgift.finance.web.FinanceDtos.ExpenseRequest;
import com.apgift.finance.web.FinanceDtos.ReasonRequest;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Owner expense management (A12). /admin/** is OWNER-only. */
@RestController
public class ExpenseController {

    private final ExpenseService expenses;

    public ExpenseController(ExpenseService expenses) {
        this.expenses = expenses;
    }

    @GetMapping(ApiPaths.ADMIN + "/expenses")
    public ExpensePage list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId, @RequestParam(required = false) String status,
            @RequestParam(required = false) String kind, @RequestParam(required = false) String q,
            @RequestParam(required = false) String orderReference, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return expenses.list(from, to, categoryId, status, kind, q, orderReference, page, size);
    }

    @GetMapping(ApiPaths.ADMIN + "/expenses/{id}")
    public ExpenseDetail get(@PathVariable long id) {
        return expenses.get(id);
    }

    @PostMapping(ApiPaths.ADMIN + "/expenses")
    public ResponseEntity<ExpenseDetail> create(@RequestBody ExpenseRequest r,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return ResponseEntity.status(201).body(expenses.create(command(r, FinanceDtos.key(r.idempotencyKey(), key))));
    }

    @PatchMapping(ApiPaths.ADMIN + "/expenses/{id}")
    public ExpenseDetail update(@PathVariable long id, @RequestBody ExpenseRequest r) {
        return expenses.update(id, command(r, null));
    }

    @PostMapping(ApiPaths.ADMIN + "/expenses/{id}/void")
    public ExpenseDetail voidExpense(@PathVariable long id, @RequestBody ReasonRequest r) {
        return expenses.voidExpense(id, r.reason(), r.version());
    }

    @PostMapping(value = ApiPaths.ADMIN + "/expenses/{id}/receipt", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ExpenseDetail attachReceipt(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        return expenses.attachReceipt(id, file);
    }

    @GetMapping(ApiPaths.ADMIN + "/expense-categories")
    public List<CategoryView> categories() {
        return expenses.categories();
    }

    @PostMapping(ApiPaths.ADMIN + "/expense-categories")
    public ResponseEntity<CategoryView> createCategory(@RequestBody CategoryRequest r) {
        return ResponseEntity.status(201).body(expenses.createCategory(new CategoryCommand(r.name(),
                r.description(), r.active(), r.displayOrder(), r.version())));
    }

    @PatchMapping(ApiPaths.ADMIN + "/expense-categories/{id}")
    public CategoryView updateCategory(@PathVariable long id, @RequestBody CategoryRequest r) {
        return expenses.updateCategory(id, new CategoryCommand(r.name(), r.description(), r.active(),
                r.displayOrder(), r.version()));
    }

    private static ExpenseCommand command(ExpenseRequest r, String key) {
        return new ExpenseCommand(r.expenseDate(), r.categoryId(), r.payee(), r.amount(), r.paymentMethod(),
                r.orderReference(), r.externalReference(), r.notes(), Boolean.TRUE.equals(r.confirmDuplicate()),
                r.version(), r.reason(), key);
    }
}
