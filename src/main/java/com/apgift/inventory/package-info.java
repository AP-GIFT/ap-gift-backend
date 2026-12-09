/**
 * Module 6: Inventory, Purchases and Suppliers (Member 6, GitHub Issue #7).
 *
 * <p>Owns: on-hand, reserved and available stock, stock movements and reservations, purchasing, receiving,
 * suppliers (exclusive owner of stock quantities). Tables: inventory_balances, inventory_reservations,
 * stock_movements, suppliers, purchases, purchase_items, stock_receipts, stock_receipt_items.
 *
 * <p>Public Java API for other modules (package {@code com.apgift.inventory.api}):
 * {@code InventoryReservationService} (Member 4: reserve, release, issue), {@code InventoryQueryService}
 * (availability and summaries), {@code InventoryCostService} (Member 7: acquisition costs). Module 6 implements the
 * catalog's {@code StockAvailabilityProvider} and the dashboard's {@code DashboardSources.Inventory}, and expects
 * Module 7 to implement {@code integration.SupplierPaymentInfoProvider}. Only {@code stock.StockLedger} changes
 * quantities, always under a row lock with one stock movement per change.
 */
package com.apgift.inventory;
