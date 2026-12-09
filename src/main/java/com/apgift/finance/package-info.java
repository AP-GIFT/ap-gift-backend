/**
 * Module 7: Payments, Expenses and Order Costing (Member 7, GitHub Issue #8).
 *
 * <p>Owns: customer, supplier and provider payments, receipt verification, expenses, balances, order costing and profit (exclusive owner of financial calculations).
 *
 * <p>Part A (implemented): payment settings (Cash on Delivery, Bank Transfer and the approved bank details), the public
 * payment method list, and the internal contracts in {@code finance.api} for Module 4 checkout and Module 5 quotation
 * acceptance: {@link com.apgift.finance.api.PaymentMethodValidator},
 * {@link com.apgift.finance.api.PaymentObligationService} (obligations, payment status, outstanding balance, bank
 * instructions), {@link com.apgift.finance.api.PaymentProofService} (private bank receipts) and
 * {@link com.apgift.finance.api.PaymentRecordingService} (owner-only payment ledger).
 *
 * <p>Not implemented yet (Part B): owner payment screens and endpoints, supplier and provider payments
 * ({@code inventory.integration.SupplierPaymentInfoProvider}), expenses, refunds, order costing, profit and financial
 * summaries.
 */
package com.apgift.finance;
