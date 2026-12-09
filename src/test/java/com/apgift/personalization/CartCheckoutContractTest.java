package com.apgift.personalization;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.apgift.personalization.api.CartCheckoutService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;

/** Cart items may only be removed inside Member 4's order transaction. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = PersonalizationTestSupport.LOCAL_ONLY)
class CartCheckoutContractTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PersonalizationTestSupport.register(registry);
    }

    @Autowired
    private CartCheckoutService checkout;

    @Test
    void removingCheckedOutItemsOutsideATransactionIsRefused() {
        assertThatThrownBy(() -> checkout.removeCheckedOutItems(1L, 0L, List.of(1L)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
