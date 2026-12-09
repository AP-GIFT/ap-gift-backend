package com.apgift.delivery.calendar;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BlockedDateRepository extends JpaRepository<BlockedDate, Long> {

    List<BlockedDate> findByDateBetweenOrderByDateAsc(LocalDate from, LocalDate to);

    List<BlockedDate> findByDateGreaterThanEqualOrderByDateAsc(LocalDate from);

    boolean existsByDate(LocalDate date);

    boolean existsByTypeAndDateBetween(BlockedDateType type, LocalDate from, LocalDate to);
}
