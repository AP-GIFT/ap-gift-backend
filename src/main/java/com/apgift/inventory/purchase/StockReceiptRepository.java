package com.apgift.inventory.purchase;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockReceiptRepository extends JpaRepository<StockReceipt, Long> {

    boolean existsByPurchaseIdAndReceiptKey(Long purchaseId, String receiptKey);

    List<StockReceipt> findByPurchaseIdOrderByCreatedAtAscIdAsc(Long purchaseId);
}
