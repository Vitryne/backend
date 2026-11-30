package com.vitryne.api.order.dto;

import com.vitryne.api.order.entity.OrderItem;
import com.vitryne.api.product.entity.Product;
import com.vitryne.api.stock.entity.Stock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderItemResponseDTOTest {

    @Test
    void devolveAPrimeiraFotoDoProduto() {
        OrderItem item = itemComFotos(List.of("https://img/1.jpg", "https://img/2.jpg"));

        assertThat(OrderItemResponseDTO.from(item).photoUrl()).isEqualTo("https://img/1.jpg");
    }

    @Test
    void devolveNullQuandoOProdutoNaoTemFoto() {
        assertThat(OrderItemResponseDTO.from(itemComFotos(List.of())).photoUrl()).isNull();
        assertThat(OrderItemResponseDTO.from(itemComFotos(null)).photoUrl()).isNull();
    }

    private static OrderItem itemComFotos(List<String> photos) {
        Product product = mock(Product.class);
        when(product.getPhotoUrls()).thenReturn(photos);

        Stock stock = mock(Stock.class);
        when(stock.getId()).thenReturn(7L);
        when(stock.getProduct()).thenReturn(product);

        OrderItem item = mock(OrderItem.class);
        when(item.getStock()).thenReturn(stock);
        when(item.getProductName()).thenReturn("Produto teste");
        when(item.getSize()).thenReturn("PP");
        when(item.getQuantity()).thenReturn(2);
        when(item.getUnitPrice()).thenReturn(BigDecimal.TEN);
        when(item.getSubtotal()).thenReturn(BigDecimal.valueOf(20));
        return item;
    }
}
