package com.apgift.accounts.backup;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface BackupRecordRepository extends JpaRepository<BackupRecord, Long> {

    List<BackupRecord> findTop50ByOrderByStartedAtDescIdDesc();

    Optional<BackupRecord> findByReference(String reference);

    Optional<BackupRecord> findFirstByStatusOrderByCompletedAtDesc(BackupRecord.Status status);

    boolean existsByStatus(BackupRecord.Status status);
}
