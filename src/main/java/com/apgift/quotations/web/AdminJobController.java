package com.apgift.quotations.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import com.apgift.quotations.job.JobDtos.CreateJobRequest;
import com.apgift.quotations.job.JobDtos.JobPage;
import com.apgift.quotations.job.JobDtos.JobView;
import com.apgift.quotations.job.JobDtos.UpdateJobRequest;
import com.apgift.quotations.job.JobType;
import com.apgift.quotations.job.OutsourcedJobService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customization and outsourced jobs (A09). Owner only. */
@RestController
@RequestMapping(ApiPaths.ADMIN + "/jobs")
public class AdminJobController {

    private final OutsourcedJobService jobs;
    private final CurrentUser currentUser;

    public AdminJobController(OutsourcedJobService jobs, CurrentUser currentUser) {
        this.jobs = jobs;
        this.currentUser = currentUser;
    }

    /** status accepts PENDING, IN_PROGRESS, COMPLETED, CANCELLED, OPEN, OVERDUE or AWAITING_DESIGN_APPROVAL. */
    @GetMapping
    public JobPage list(@RequestParam(required = false) String q, @RequestParam(required = false) JobType type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate,
            @RequestParam(required = false) String orderReference,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return jobs.list(q, type, status, dueDate, orderReference, page, size);
    }

    @GetMapping("/{id}")
    public JobView get(@PathVariable long id) {
        return jobs.get(id);
    }

    @PostMapping
    public ResponseEntity<JobView> create(@Valid @RequestBody CreateJobRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(jobs.create(request, currentUser.id()));
    }

    @PatchMapping("/{id}")
    public JobView update(@PathVariable long id, @Valid @RequestBody UpdateJobRequest request) {
        return jobs.update(id, request, currentUser.id());
    }
}
