package com.apgift.accounts.security;

import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the single OWNER account at start-up from OWNER_* environment variables, but
 * only while no owner exists. It never changes an existing account, never promotes a
 * customer, and never logs the password. Remove OWNER_PASSWORD from .env afterwards.
 */
@Component
public class OwnerAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OwnerAccountInitializer.class);

    private final SecurityProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public OwnerAccountInitializer(SecurityProperties properties, UserRepository users,
            PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        SecurityProperties.Owner owner = properties.owner();
        if (users.existsByRole(UserRole.OWNER)) {
            if (owner.password() != null && !owner.password().isBlank()) {
                log.warn("An owner account already exists; OWNER_PASSWORD is ignored. Remove it from .env.");
            }
            return;
        }
        if (!owner.isConfigured()) {
            log.info("No owner account yet. Set OWNER_EMAIL, OWNER_PASSWORD, OWNER_FULL_NAME and OWNER_PHONE "
                    + "and restart to create it.");
            return;
        }
        String email = ContactNormalizer.email(owner.email());
        String phone = ContactNormalizer.phone(owner.phone());
        String problem = PasswordPolicy.check(owner.password());
        if (phone == null) {
            problem = "OWNER_PHONE is not a valid Sri Lankan phone number";
        } else if (owner.fullName() == null || owner.fullName().isBlank()) {
            problem = "OWNER_FULL_NAME is required";
        } else if (users.existsByEmail(email) || users.existsByPhone(phone)) {
            problem = "OWNER_EMAIL or OWNER_PHONE already belongs to another account";
        }
        if (problem != null) {
            throw new IllegalStateException("Owner account not created: " + problem + ".");
        }
        users.save(new User(owner.fullName().trim(), email, phone, passwordEncoder.encode(owner.password()),
                UserRole.OWNER));
        log.info("Owner account created for {}. Remove OWNER_PASSWORD from .env now.", email);
    }
}
