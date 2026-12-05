package vn.shop.perfume.inventory;

/** Sự kiện: tồn kho thực tế <= ngưỡng sau khi trừ kho. Sprint 3 sẽ đẩy ra n8n qua outbox. */
public record LowStockDetected(long variantId, String sku, int stockQty, int threshold) {}
