package com.tutorial.dataaccess.repository;

/**
 * DTO projection dạng record: JPQL "select new ...OrderSummary(...)" gọi thẳng constructor này.
 * Không phải entity → không vào persistence context, không snapshot, không dirty checking, không lazy loading.
 */
public record OrderSummary(Long id, String symbol, int quantity, long executionCount) {
}
