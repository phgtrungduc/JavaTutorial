package com.tutorial.web.order;

import java.util.List;

/**
 * DTO phân trang tự định nghĩa (01-spring-mvc-rest-api.md, Phần 7.5). Không serialize thẳng
 * {@code PageImpl} của Spring Data vì cấu trúc JSON của nó không được cam kết ổn định.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(List<T> all, int page, int size) {
        int from = Math.min(page * size, all.size());
        int to = Math.min(from + size, all.size());
        int totalPages = (int) Math.ceil(all.size() / (double) size);
        return new PageResponse<>(all.subList(from, to), page, size, all.size(), totalPages);
    }
}
