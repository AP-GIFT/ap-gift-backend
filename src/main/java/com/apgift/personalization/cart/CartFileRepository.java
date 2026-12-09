package com.apgift.personalization.cart;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartFileRepository extends JpaRepository<CartFile, Long> {

    Optional<CartFile> findByCartIdAndStoredFileId(Long cartId, Long storedFileId);

    long countByCartId(Long cartId);

    @Modifying
    @Query("update CartFile f set f.cartId = :target where f.cartId = :source")
    int moveFiles(@Param("source") Long source, @Param("target") Long target);
}
