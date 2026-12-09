package com.apgift.accounts.user;

/** DISABLED accounts cannot sign in and their existing tokens stop working on /me. */
public enum AccountStatus {
    ACTIVE,
    DISABLED
}
