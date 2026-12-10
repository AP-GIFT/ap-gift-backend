package com.apgift.quotations.job;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobStatusHistoryRepository extends JpaRepository<JobStatusHistory, Long> {

    List<JobStatusHistory> findByJobIdOrderByCreatedAtAscIdAsc(Long jobId);
}
