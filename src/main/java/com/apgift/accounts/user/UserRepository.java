package com.apgift.accounts.user;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Internal to the accounts module. Other modules use {@link com.apgift.accounts.security.CurrentUser}. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String normalizedEmail);

    Optional<User> findByPhone(String normalizedPhone);

    boolean existsByEmail(String normalizedEmail);

    boolean existsByEmailAndIdNot(String normalizedEmail, Long id);

    boolean existsByPhoneAndIdNot(String normalizedPhone, Long id);

    boolean existsByPhone(String normalizedPhone);

    boolean existsByRole(UserRole role);
}
