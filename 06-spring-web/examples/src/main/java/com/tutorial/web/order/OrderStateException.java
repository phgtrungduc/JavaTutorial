package com.tutorial.web.order;

/**
 * Thao tác xung đột với trạng thái hiện tại của resource (vd hủy lệnh đã hủy) -> 409 Conflict.
 * Phân biệt: 400 = request sai cú pháp/dữ liệu; 409 = request đúng nhưng mâu thuẫn trạng thái server;
 * 422 = hiểu request nhưng vi phạm quy tắc ngữ nghĩa (Phần 4.2).
 */
public class OrderStateException extends RuntimeException {
    public OrderStateException(String message) {
        super(message);
    }
}
