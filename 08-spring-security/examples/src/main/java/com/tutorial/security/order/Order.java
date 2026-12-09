package com.tutorial.security.order;

/** Lệnh đặt; {@code owner} = username người đặt, dùng để kiểm tra ownership (chống IDOR). */
public record Order(long id, String owner, String symbol, int quantity, String status) {}
