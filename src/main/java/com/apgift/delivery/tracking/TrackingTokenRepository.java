package com.apgift.delivery.tracking;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TrackingTokenRepository extends JpaRepository<TrackingToken, String> {
}
