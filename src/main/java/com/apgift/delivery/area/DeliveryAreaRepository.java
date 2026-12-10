package com.apgift.delivery.area;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeliveryAreaRepository extends JpaRepository<DeliveryArea, Long> {

    List<DeliveryArea> findAllByOrderByDistrictAscNameAsc();

    List<DeliveryArea> findByActiveTrueOrderByDistrictAscNameAsc();

    @Query("""
            select a from DeliveryArea a
            where a.active = true and lower(trim(a.district)) = lower(:district)
              and (a.town is null or trim(a.town) = '' or lower(trim(a.town)) = lower(:town))
            order by case when a.town is null or trim(a.town) = '' then 1 else 0 end, a.id
            """)
    List<DeliveryArea> findActiveMatches(@Param("district") String district, @Param("town") String town);

    @Query("""
            select count(a) > 0 from DeliveryArea a
            where lower(a.district) = lower(:district) and lower(coalesce(a.town, '')) = lower(:town)
              and (:excludeId is null or a.id <> :excludeId)
            """)
    boolean existsPlace(@Param("district") String district, @Param("town") String town,
            @Param("excludeId") Long excludeId);
}
