package com.tutorial.dataaccess.repository;

/**
 * Closed interface projection: Spring Data chỉ SELECT đúng các cột tương ứng với getter,
 * rồi trả về một proxy implement interface này (02-spring-data-sql-database.md, Phần 3.2).
 */
public interface OrderView {
    Long getId();
    String getSymbol();
    int getQuantity();
}
