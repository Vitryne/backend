package com.vitryne.api.order.service;

import com.vitryne.api.address.entity.Address;
import com.vitryne.api.cart.entity.Cart;
import com.vitryne.api.cart.entity.CartItem;
import com.vitryne.api.cart.repository.CartItemRepository;
import com.vitryne.api.cart.repository.CartRepository;
import com.vitryne.api.client.entity.Client;
import com.vitryne.api.client.entity.ClientAddress;
import com.vitryne.api.client.service.ClientAddressService;
import com.vitryne.api.order.dto.CancelOrderRequestDTO;
import com.vitryne.api.order.dto.CheckoutRequestDTO;
import com.vitryne.api.order.dto.CheckoutResponseDTO;
import com.vitryne.api.order.dto.CheckoutReviewResponseDTO;
import com.vitryne.api.order.dto.OrderResponseDTO;
import com.vitryne.api.order.dto.RejectOrderRequestDTO;
import com.vitryne.api.order.dto.UpdateOrderStatusRequestDTO;
import com.vitryne.api.order.entity.CheckoutIdempotency;
import com.vitryne.api.order.entity.Order;
import com.vitryne.api.order.enums.CanceledBy;
import com.vitryne.api.order.enums.ClientCancellationReason;
import com.vitryne.api.order.enums.OrderStatus;
import com.vitryne.api.order.enums.StoreRejectionReason;
import com.vitryne.api.order.exception.InvalidOrderStatusTransitionException;
import com.vitryne.api.order.enums.ReviewIssueType;
import com.vitryne.api.order.event.OrderChangedEvent;
import com.vitryne.api.order.exception.OrderNotFoundException;
import com.vitryne.api.order.repository.CheckoutIdempotencyRepository;
import com.vitryne.api.order.repository.OrderRepository;
import com.vitryne.api.payment.entity.Payment;
import com.vitryne.api.payment.enums.PaymentMethod;
import com.vitryne.api.payment.enums.PaymentResult;
import com.vitryne.api.payment.service.PaymentSimulator;
import com.vitryne.api.product.entity.Product;
import com.vitryne.api.stock.entity.Stock;
import com.vitryne.api.stock.repository.StockRepository;
import com.vitryne.api.store.entity.Store;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final Long USER_ID = 10L;
    private static final Long OWNER_ID = 99L;
    private static final Long STOCK_P = 101L;
    private static final Long STOCK_M = 102L;
    private static final String KEY = "3f1c9a2e-5b7d-4e8f-9a10-2b3c4d5e6f70";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CartRepository cartRepository;

    @Mock
    private CartItemRepository cartItemRepository;

    @Mock
    private StockRepository stockRepository;

    @Mock
    private PaymentSimulator paymentSimulator;

    @Mock
    private ClientAddressService clientAddressService;

    @Mock
    private CheckoutIdempotencyRepository checkoutIdempotencyRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private CheckoutEvaluator checkoutEvaluator = new CheckoutEvaluator(new ShippingPolicy(new java.math.BigDecimal("10.90")));

    @Spy
    private OrderAcceptancePolicy acceptancePolicy = new OrderAcceptancePolicy(Duration.ofMinutes(30));

    @InjectMocks
    private OrderService service;

    private final Store store = Store.builder().id(1L).name("Loja").build();

    // ---------- revisão ----------

    @Test
    void revisaoDeveRetornarValoresSemAlterarCarrinhoNemEstoque() {
        Product product = product(1L, "19.90", "ACTIVE");
        Stock p = stock(STOCK_P, product, "P", 5);
        Cart cart = cart(line(p, 2, "25.00"));
        carrinhoEEndereco(cart);

        CheckoutReviewResponseDTO review = service.review(USER_ID);

        assertThat(review.canConfirm()).isTrue();
        assertThat(review.reviewToken()).isNotBlank();
        assertThat(review.storeId()).isEqualTo(1L);
        assertThat(review.deliveryAddressId()).isEqualTo(40L);
        assertThat(review.deliveryAddress().city()).isEqualTo("Maringá");
        assertThat(review.itemsSubtotal()).isEqualByComparingTo("39.80");
        assertThat(review.shippingAmount()).isEqualByComparingTo("10.90");
        assertThat(review.totalAmount()).isEqualByComparingTo("50.70");
        assertThat(review.items().getFirst().cartUnitPrice()).isEqualByComparingTo("25.00");
        assertThat(review.items().getFirst().currentUnitPrice()).isEqualByComparingTo("19.90");
        assertThat(review.items().getFirst().availableQuantity()).isEqualTo(5);
        assertThat(review.issues()).singleElement()
                .satisfies(issue -> {
                    assertThat(issue.type()).isEqualTo(ReviewIssueType.PRICE_CHANGED);
                    assertThat(issue.blocking()).isFalse();
                });

        assertThat(p.getQuantity()).isEqualTo(5);
        assertThat(cart.getItems().getFirst().getUnitPrice()).isEqualByComparingTo("25.00");
        verify(cartRepository, never()).saveAndFlush(any());
        verifyNoInteractions(orderRepository, paymentSimulator, stockRepository);
    }

    @Test
    void revisaoComCarrinhoVazioDeveRetornarConflito() {
        when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.review(USER_ID))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void revisaoSemClienteCadastradoDeveBloquearPorEndereco() {
        Cart cart = cart(line(stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 5), 1, "19.90"));
        when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.of(cart));
        when(clientAddressService.findDeliveryAddress(USER_ID)).thenReturn(Optional.empty());

        CheckoutReviewResponseDTO review = service.review(USER_ID);

        assertThat(review.canConfirm()).isFalse();
        assertThat(review.reviewToken()).isNull();
        assertThat(review.deliveryAddress()).isNull();
        assertThat(review.deliveryAddressId()).isNull();
        assertThat(review.issues()).extracting(i -> i.type())
                .containsExactly(ReviewIssueType.INVALID_DELIVERY_ADDRESS);
    }

    @Test
    void pagamentoAprovadoDeveCriarPedidoComValoresDaRevisao() {
        Product product = product(1L, "19.90", "ACTIVE");
        Stock p = stock(STOCK_P, product, "P", 5);
        Stock m = stock(STOCK_M, product, "M", 1);
        Cart cart = cart(line(p, 2, "15.00"), line(m, 1, "15.00"));
        prepararCheckout(cart);
        String token = service.review(USER_ID).reviewToken();

        simularPagamento(PaymentResult.APPROVED);
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(i -> i.getArgument(0));

        CheckoutResponseDTO response = service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO(token, PaymentMethod.CREDIT_CARD, null)
        );

        verify(paymentSimulator).process(
                eq(USER_ID), argThat(v -> v.compareTo(new BigDecimal("70.60")) == 0),
                eq(PaymentMethod.CREDIT_CARD), isNull()
        );

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).saveAndFlush(captor.capture());
        Order order = captor.getValue();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.AWAITING_ACCEPTANCE);
        assertThat(order.getStore()).isSameAs(store);
        assertThat(order.getCustomerName()).isEqualTo("Cliente");
        assertThat(order.getShippingAmount()).isEqualByComparingTo("10.90");
        assertThat(order.getTotalAmount()).isEqualByComparingTo("70.60");
        assertThat(order.getDeliveryAddress().getZipCode()).isEqualTo("87000000");
        assertThat(order.getItems()).hasSize(2);

        assertThat(p.getQuantity()).isEqualTo(3);
        assertThat(m.getQuantity()).isZero();

        assertThat(cart.getItems()).isEmpty();
        verify(cartRepository).saveAndFlush(cart);

        assertThat(response.payment().result()).isEqualTo(PaymentResult.APPROVED);
        assertThat(response.order().shippingAmount()).isEqualByComparingTo("10.90");
        assertThat(response.order().itemsSubtotal()).isEqualByComparingTo("59.70");
        assertThat(response.order().deliveryAddress().state()).isEqualTo("PR");

        ArgumentCaptor<OrderChangedEvent> event = ArgumentCaptor.forClass(OrderChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(OrderChangedEvent.Type.ORDER_CREATED);
        assertThat(event.getValue().order()).isSameAs(response.order());
    }

    @Test
    void precoAlteradoDepoisDaRevisaoDeveRecusarSemCobrar() {
        Product product = product(1L, "19.90", "ACTIVE");
        Stock p = stock(STOCK_P, product, "P", 5);
        Cart cart = cart(line(p, 2, "19.90"));
        prepararCheckout(cart);
        String token = service.review(USER_ID).reviewToken();

        ReflectionTestUtils.setField(product, "price", new BigDecimal("29.90"));

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO(token, PaymentMethod.PIX, null)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Revise novamente");

        verifyNoInteractions(paymentSimulator, orderRepository);
        assertThat(p.getQuantity()).isEqualTo(5);
    }

    @Test
    void pagamentoRecusadoDeveRegistrarPagamentoSemCriarPedidoNemAlterarCarrinhoOuEstoque() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 5);
        Cart cart = cart(line(p, 2, "19.90"));
        prepararCheckout(cart);
        String token = service.review(USER_ID).reviewToken();
        simularPagamento(PaymentResult.DECLINED);

        CheckoutResponseDTO response = service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO(token, PaymentMethod.PIX, PaymentResult.DECLINED)
        );

        assertThat(response.order()).isNull();
        assertThat(response.payment().result()).isEqualTo(PaymentResult.DECLINED);
        assertThat(response.payment().amount()).isEqualByComparingTo("50.70");
        assertThat(p.getQuantity()).isEqualTo(5);
        assertThat(cart.getItems()).hasSize(1);
        verify(orderRepository, never()).saveAndFlush(any());
        verify(cartRepository, never()).saveAndFlush(any());
    }

    @Test
    void carrinhoVazioDeveRetornarConflitoSemProcessarPagamento() {
        when(cartRepository.lockUserForCartMutation(USER_ID)).thenReturn(Optional.of(USER_ID));
        when(cartItemRepository.findStockIdsByUserId(USER_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO("token", PaymentMethod.PIX, null)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        verifyNoInteractions(paymentSimulator);
    }

    @Test
    void estoqueInsuficienteNoCheckoutDeveRetornarConflitoSemProcessarPagamento() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 1);
        Cart cart = cart(line(p, 2, "19.90"));
        prepararCheckout(cart);

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO("token", PaymentMethod.PIX, null)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Estoque insuficiente");

        verifyNoInteractions(paymentSimulator);
        assertThat(p.getQuantity()).isEqualTo(1);
    }

    @Test
    void produtoInativoNoCheckoutDeveRetornarConflito() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "INACTIVE"), "P", 5);
        Cart cart = cart(line(p, 1, "19.90"));
        prepararCheckout(cart);

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO("token", PaymentMethod.PIX, null)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("não está mais disponível");

        verifyNoInteractions(paymentSimulator);
    }

    // ---------- idempotência ----------

    @Test
    void confirmacaoDeveRegistrarChaveVinculadaAoClienteEAoPagamento() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 5);
        prepararCheckout(cart(line(p, 1, "19.90")));
        String token = service.review(USER_ID).reviewToken();
        simularPagamento(PaymentResult.APPROVED);
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(i -> i.getArgument(0));

        CheckoutResponseDTO response = service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO(token, PaymentMethod.PIX, null)
        );

        ArgumentCaptor<CheckoutIdempotency> captor = ArgumentCaptor.forClass(CheckoutIdempotency.class);
        verify(checkoutIdempotencyRepository).save(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo(KEY);
        assertThat(captor.getValue().getPayment().isApproved()).isTrue();
        assertThat(response.replayed()).isFalse();
    }

    @Test
    void recusaTambemConsomeAChave() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 5);
        prepararCheckout(cart(line(p, 1, "19.90")));
        String token = service.review(USER_ID).reviewToken();
        simularPagamento(PaymentResult.DECLINED);

        service.checkout(USER_ID, KEY, new CheckoutRequestDTO(token, PaymentMethod.PIX, PaymentResult.DECLINED));

        verify(checkoutIdempotencyRepository).save(any(CheckoutIdempotency.class));
    }

    @Test
    void repeticaoComMesmaChaveDeveDevolverPedidoExistenteSemNovaCobrancaNemBaixa() {
        CheckoutRequestDTO request = new CheckoutRequestDTO("token", PaymentMethod.PIX, null);
        Payment payment = new Payment(USER_ID, new BigDecimal("19.90"), PaymentMethod.PIX, PaymentResult.APPROVED);
        ReflectionTestUtils.setField(payment, "id", 7L);
        Order order = Order.place(USER_ID, "Cliente", store, payment, CheckoutEvaluatorTest.address(), new BigDecimal("0.00"),
                Instant.now().plusSeconds(1800));
        ReflectionTestUtils.setField(order, "id", 70L);
        jaProcessada(request, payment);
        when(orderRepository.findByPaymentId(7L)).thenReturn(Optional.of(order));

        CheckoutResponseDTO response = service.checkout(USER_ID, KEY, request);

        assertThat(response.replayed()).isTrue();
        assertThat(response.order().id()).isEqualTo(70L);
        assertThat(response.payment().id()).isEqualTo(7L);
        verifyNoInteractions(paymentSimulator, stockRepository, cartItemRepository);
        verify(orderRepository, never()).saveAndFlush(any());
        verify(checkoutIdempotencyRepository, never()).save(any());
    }

    @Test
    void repeticaoDeRecusaDeveDevolverMesmaRecusa() {
        CheckoutRequestDTO request = new CheckoutRequestDTO("token", PaymentMethod.PIX, PaymentResult.DECLINED);
        Payment payment = new Payment(USER_ID, new BigDecimal("19.90"), PaymentMethod.PIX, PaymentResult.DECLINED);
        jaProcessada(request, payment);

        CheckoutResponseDTO response = service.checkout(USER_ID, KEY, request);

        assertThat(response.replayed()).isTrue();
        assertThat(response.order()).isNull();
        assertThat(response.payment().result()).isEqualTo(PaymentResult.DECLINED);
        verifyNoInteractions(paymentSimulator);
        verify(orderRepository, never()).findByPaymentId(any());
    }

    @Test
    void chaveReutilizadaComOutrosDadosDeveSerRecusada() {
        Payment payment = new Payment(USER_ID, new BigDecimal("19.90"), PaymentMethod.PIX, PaymentResult.DECLINED);
        jaProcessada(new CheckoutRequestDTO("token", PaymentMethod.PIX, PaymentResult.DECLINED), payment);

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO("token", PaymentMethod.PIX, PaymentResult.APPROVED)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);

        verifyNoInteractions(paymentSimulator);
    }

    @Test
    void chaveDeveSerConsultadaSomenteNoEscopoDoCliente() {
        when(cartRepository.lockUserForCartMutation(USER_ID)).thenReturn(Optional.of(USER_ID));
        when(cartItemRepository.findStockIdsByUserId(USER_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.checkout(
                USER_ID, KEY, new CheckoutRequestDTO("token", PaymentMethod.PIX, null)
        )).isInstanceOf(ResponseStatusException.class);

        verify(checkoutIdempotencyRepository).findByUserIdAndIdempotencyKey(USER_ID, KEY);
    }

    @Test
    void chaveAusenteOuInvalidaDeveSerRecusadaAntesDeTravarOCarrinho() {
        CheckoutRequestDTO request = new CheckoutRequestDTO("token", PaymentMethod.PIX, null);

        for (String key : new String[]{null, "", "curta", "com espaço 12345", "x".repeat(101)}) {
            assertThatThrownBy(() -> service.checkout(USER_ID, key, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }

        verifyNoInteractions(cartRepository, paymentSimulator, checkoutIdempotencyRepository);
    }

    // ---------- status ----------

    @Test
    void lojistaAceitaPedidoTravandoAntesDeLer() {
        Order order = pedido();
        lojaEncontra(order);

        OrderResponseDTO response = service.updateStatus(
                OWNER_ID, 5L, new UpdateOrderStatusRequestDTO(OrderStatus.CONFIRMED)
        );

        assertThat(response.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(response.cancellation()).isNull();
        var inOrder = inOrder(orderRepository);
        inOrder.verify(orderRepository).lockByIdAndStoreOwnerId(5L, OWNER_ID);
        inOrder.verify(orderRepository).findByIdAndStoreOwnerId(5L, OWNER_ID);
        verifyNoInteractions(stockRepository);

        ArgumentCaptor<OrderChangedEvent> event = ArgumentCaptor.forClass(OrderChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(OrderChangedEvent.Type.ORDER_UPDATED);
    }

    @Test
    void transicaoInvalidaNaoSalva() {
        Order order = pedido();
        lojaEncontra(order);

        assertThatThrownBy(() -> service.updateStatus(
                OWNER_ID, 5L, new UpdateOrderStatusRequestDTO(OrderStatus.PREPARING)
        )).isInstanceOf(InvalidOrderStatusTransitionException.class);

        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void pedidoDeOutraLojaDeveRetornarNaoEncontrado() {
        when(orderRepository.lockByIdAndStoreOwnerId(5L, OWNER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(
                OWNER_ID, 5L, new UpdateOrderStatusRequestDTO(OrderStatus.CONFIRMED)
        )).isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> service.rejectByStore(
                OWNER_ID, 5L, new RejectOrderRequestDTO(StoreRejectionReason.STORE_CLOSED)
        )).isInstanceOf(OrderNotFoundException.class);

        verify(orderRepository, never()).findByIdAndStoreOwnerId(any(), any());
        verifyNoInteractions(stockRepository);
    }

    @Test
    void recusaDaLojaDevolveOEstoque() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 3);
        Stock m = stock(STOCK_M, product(2L, "29.90", "ACTIVE"), "M", 0);
        Order order = pedido();
        order.addItem(p, 2, new BigDecimal("19.90"));
        order.addItem(m, 1, new BigDecimal("29.90"));
        lojaEncontra(order);
        estoqueDoPedido(p, m);

        OrderResponseDTO response = service.rejectByStore(
                OWNER_ID, 5L, new RejectOrderRequestDTO(StoreRejectionReason.ITEM_UNAVAILABLE)
        );

        assertThat(response.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(response.cancellation().canceledBy()).isEqualTo(CanceledBy.STORE);
        assertThat(response.cancellation().reason()).isEqualTo("ITEM_UNAVAILABLE");
        assertThat(p.getQuantity()).isEqualTo(5);
        assertThat(m.getQuantity()).isEqualTo(1);
        verificaEventoDeAtualizacao(response);
    }

    @Test
    void recusaRecusadaNaoDevolveEstoque() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 3);
        Order order = pedido();
        order.addItem(p, 2, new BigDecimal("19.90"));
        order.advanceTo(OrderStatus.CONFIRMED);
        lojaEncontra(order);

        assertThatThrownBy(() -> service.rejectByStore(
                OWNER_ID, 5L, new RejectOrderRequestDTO(StoreRejectionReason.ITEM_UNAVAILABLE)
        )).isInstanceOf(InvalidOrderStatusTransitionException.class);

        assertThat(p.getQuantity()).isEqualTo(3);
        verifyNoInteractions(stockRepository);
        verify(orderRepository, never()).saveAndFlush(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void clienteCancelaEDevolveOEstoque() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 0);
        Order order = pedido();
        order.addItem(p, 2, new BigDecimal("19.90"));
        order.advanceTo(OrderStatus.CONFIRMED);
        clienteEncontra(order);
        estoqueDoPedido(p);

        OrderResponseDTO response = service.cancelByClient(
                USER_ID, 5L, new CancelOrderRequestDTO(ClientCancellationReason.CHANGED_MIND)
        );

        assertThat(response.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(response.cancellation().canceledBy()).isEqualTo(CanceledBy.CLIENT);
        assertThat(response.cancellation().reason()).isEqualTo("CHANGED_MIND");
        assertThat(response.cancellation().canceledAt()).isNotNull();
        assertThat(p.getQuantity()).isEqualTo(2);
        var inOrder = inOrder(orderRepository);
        inOrder.verify(orderRepository).lockByIdAndUserId(5L, USER_ID);
        inOrder.verify(orderRepository).findByIdAndUserId(5L, USER_ID);
        verificaEventoDeAtualizacao(response);
    }

    @Test
    void pedidoDeOutroClienteNaoECancelado() {
        when(orderRepository.lockByIdAndUserId(5L, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancelByClient(
                USER_ID, 5L, new CancelOrderRequestDTO(ClientCancellationReason.CHANGED_MIND)
        )).isInstanceOf(OrderNotFoundException.class);

        verifyNoInteractions(stockRepository);
    }

    @Test
    void expiracaoSemAceiteDevolveEstoqueEPublicaAtualizacao() {
        Stock p = stock(STOCK_P, product(1L, "19.90", "ACTIVE"), "P", 0);
        Order order = Order.place(USER_ID, "Cliente", store,
                new Payment(USER_ID, new BigDecimal("10.00"), PaymentMethod.PIX, PaymentResult.APPROVED),
                CheckoutEvaluatorTest.address(), new BigDecimal("0.00"), Instant.now().minusSeconds(60));
        ReflectionTestUtils.setField(order, "id", 5L);
        order.addItem(p, 2, new BigDecimal("19.90"));
        when(orderRepository.lockNextOverdueAcceptance(any())).thenReturn(Optional.of(5L));
        when(orderRepository.findWithDetailsById(5L)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        estoqueDoPedido(p);

        assertThat(service.expireNextOverdueAcceptance()).contains(5L);

        ArgumentCaptor<OrderChangedEvent> event = ArgumentCaptor.forClass(OrderChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(OrderChangedEvent.Type.ORDER_UPDATED);
        assertThat(event.getValue().order().status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(event.getValue().order().cancellation().canceledBy()).isEqualTo(CanceledBy.SYSTEM);
    }

    // ---------- apoio ----------

    private void verificaEventoDeAtualizacao(OrderResponseDTO response) {
        ArgumentCaptor<OrderChangedEvent> event = ArgumentCaptor.forClass(OrderChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo(OrderChangedEvent.Type.ORDER_UPDATED);
        assertThat(event.getValue().order()).isSameAs(response);
    }

    private Order pedido() {
        Order order = Order.place(USER_ID, "Cliente", store,
                new Payment(USER_ID, new BigDecimal("10.00"), PaymentMethod.PIX, PaymentResult.APPROVED),
                CheckoutEvaluatorTest.address(), new BigDecimal("0.00"), Instant.now().plusSeconds(1800));
        ReflectionTestUtils.setField(order, "id", 5L);
        return order;
    }

    private void lojaEncontra(Order order) {
        when(orderRepository.lockByIdAndStoreOwnerId(5L, OWNER_ID)).thenReturn(Optional.of(5L));
        when(orderRepository.findByIdAndStoreOwnerId(5L, OWNER_ID)).thenReturn(Optional.of(order));
        lenient().when(orderRepository.saveAndFlush(order)).thenReturn(order);
    }

    private void clienteEncontra(Order order) {
        when(orderRepository.lockByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(5L));
        when(orderRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(order));
        lenient().when(orderRepository.saveAndFlush(order)).thenReturn(order);
    }

    private void estoqueDoPedido(Stock... stocks) {
        List<Long> ids = java.util.Arrays.stream(stocks).map(Stock::getId).toList();
        when(orderRepository.findStockIdsByOrderId(5L)).thenReturn(ids);
        when(stockRepository.lockAllByIdForUpdate(ids)).thenReturn(List.of(stocks));
    }

    private void carrinhoEEndereco(Cart cart) {
        lenient().when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.of(cart));
        Client client = new Client(null, "Cliente", "11111111111");
        ClientAddress address = new ClientAddress(client, CheckoutEvaluatorTest.address());
        ReflectionTestUtils.setField(address, "id", 40L);
        lenient().when(clientAddressService.findDeliveryAddress(USER_ID)).thenReturn(Optional.of(address));
    }

    private void prepararCheckout(Cart cart) {
        carrinhoEEndereco(cart);
        List<Long> ids = cart.getItems().stream().map(i -> i.getStock().getId()).toList();
        when(cartRepository.lockUserForCartMutation(USER_ID)).thenReturn(Optional.of(USER_ID));
        when(cartItemRepository.findStockIdsByUserId(USER_ID)).thenReturn(ids);
        when(stockRepository.lockAllByIdForUpdate(anyCollection())).thenReturn(List.of());
    }

    /** Registra a confirmação como já processada, com o hash calculado pelo próprio serviço. */
    private void jaProcessada(CheckoutRequestDTO request, Payment payment) {
        String hash = (String) ReflectionTestUtils.invokeMethod(OrderService.class, "requestHash", request);
        when(cartRepository.lockUserForCartMutation(USER_ID)).thenReturn(Optional.of(USER_ID));
        when(checkoutIdempotencyRepository.findByUserIdAndIdempotencyKey(USER_ID, KEY))
                .thenReturn(Optional.of(new CheckoutIdempotency(USER_ID, KEY, hash, payment)));
    }

    private void simularPagamento(PaymentResult result) {
        when(paymentSimulator.process(eq(USER_ID), any(), any(), any()))
                .thenAnswer(i -> new Payment(USER_ID, i.getArgument(1), i.getArgument(2), result));
    }

    private Cart cart(CartItem... items) {
        Cart cart = Cart.builder()
                .id(20L)
                .userId(USER_ID)
                .totalValueForecast(new BigDecimal("0.00"))
                .build();

        long itemId = 30L;
        for (CartItem item : items) {
            item.setId(itemId++);
            item.setCart(cart);
            cart.getItems().add(item);
        }

        return cart;
    }

    private CartItem line(Stock stock, int quantity, String unitPrice) {
        return CartItem.builder()
                .stock(stock)
                .quantity(quantity)
                .unitPrice(new BigDecimal(unitPrice))
                .build();
    }

    private Product product(Long productId, String price, String status) {
        Product product = Product.builder()
                .name("Camiseta")
                .description("Camiseta de algodão")
                .price(new BigDecimal(price))
                .type("camiseta")
                .status(status)
                .photoUrls(List.of("https://example.com/camiseta.jpg"))
                .store(store)
                .build();

        ReflectionTestUtils.setField(product, "id", productId);
        return product;
    }

    private Stock stock(Long id, Product product, String size, int quantity) {
        Stock stock = new Stock(product, size, quantity);
        ReflectionTestUtils.setField(stock, "id", id);
        return stock;
    }
}
