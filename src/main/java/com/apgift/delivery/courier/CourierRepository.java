package com.apgift.delivery.courier;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CourierRepository extends JpaRepository<Courier, Long> {

    List<Courier> findAllByOrderByActiveDescNameAsc();

    @Query("select c from Courier c where lower(c.name) = lower(:name)")
    Optional<Courier> findByNameIgnoreCase(String name);
}
