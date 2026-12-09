package com.apgift.personalization.cart;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    @Modifying
    @Query("update CartItem i set i.cart = :target where i.cart = :source")
    int moveTopLevelItems(@Param("source") Cart source, @Param("target") Cart target);
}
