package com.vitryne.api.order.dto;

import com.vitryne.api.order.entity.OrderItem;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

public record OrderItemResponseDTO(
        Long id,
        Long stockId,
        String productName,
        String size,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal subtotal,

        @Schema(description = "Primeira foto do produto; null se o produto não tem foto")
        String photoUrl
) {
    public static OrderItemResponseDTO from(OrderItem item) {
        return new OrderItemResponseDTO(
                item.getId(),
                item.getStock().getId(),
                item.getProductName(),
                item.getSize(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getSubtotal(),
                firstPhoto(item)
        );
    }

    private static String firstPhoto(OrderItem item) {
        List<String> photos = item.getStock().getProduct().getPhotoUrls();

        return photos == null || photos.isEmpty() ? null : photos.getFirst();
    }
}
