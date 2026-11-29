package com.vitryne.api.order;

import com.jayway.jsonpath.JsonPath;
import com.vitryne.api.support.PostgresIntegrationTest;
import com.vitryne.api.support.PurchaseFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Nome do cliente nos pedidos da loja (ETI-432). */
class StoreOrderCustomerNameIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private PurchaseFixtures fx;
    private PurchaseFixtures.Shop shop;
    private long stock;

    @BeforeEach
    void setUp() {
        fx = new PurchaseFixtures(jdbc);
        shop = fx.shop();
        stock = fx.stock(fx.product(shop), "M", 10);
    }

    @Test
    void lojaRecebeONomeDoClienteNaListaENoDetalhe() throws Exception {
        long ana = consumerNamed("Ana Souza");
        long bruno = consumerNamed("Bruno Lima");
        long orderAna = placeOrder(ana);
        long orderBruno = placeOrder(bruno);

        mvc.perform(asOwner(get("/store/orders")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + orderAna + ")].customerName").value(contains("Ana Souza")))
                .andExpect(jsonPath("$[?(@.id == " + orderBruno + ")].customerName").value(contains("Bruno Lima")));

        mvc.perform(asOwner(get("/store/orders/" + orderAna)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("Ana Souza"));
    }

    @Test
    void naoExpoeCpfNemEmailDoCliente() throws Exception {
        long ana = consumerNamed("Ana Souza");
        long order = placeOrder(ana);
        Map<String, Object> client = jdbc.queryForMap("""
                SELECT c.cpf, u.email FROM client c JOIN users u ON u.id = c.user_id WHERE u.id = ?
                """, ana);

        for (String path : new String[]{"/store/orders", "/store/orders/" + order}) {
            String body = mvc.perform(asOwner(get(path)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(body)
                    .contains("Ana Souza")
                    .doesNotContain((String) client.get("cpf"), (String) client.get("email"));
        }
    }

    /** O pedido guarda o nome da compra: renomear o cliente depois não muda o pedido. */
    @Test
    void nomeFicaGravadoNoPedido() throws Exception {
        long ana = consumerNamed("Ana Souza");
        long order = placeOrder(ana);

        jdbc.update("UPDATE client SET name = 'Ana Souza Lima' WHERE user_id = ?", ana);

        mvc.perform(asOwner(get("/store/orders/" + order)))
                .andExpect(jsonPath("$.customerName").value("Ana Souza"));
    }

    private long consumerNamed(String name) {
        long user = fx.consumer();
        jdbc.update("UPDATE client SET name = ? WHERE user_id = ?", name, user);
        return user;
    }

    private long placeOrder(long userId) throws Exception {
        fx.cartItem(userId, stock, 1);
        MvcResult review = mvc.perform(asClient(userId, get("/orders/checkout/review")))
                .andExpect(status().isOk())
                .andReturn();
        String token = JsonPath.read(review.getResponse().getContentAsString(), "$.reviewToken");

        MvcResult result = mvc.perform(asClient(userId, post("/orders/checkout"))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content("{\"reviewToken\": \"" + token
                                + "\", \"paymentMethod\": \"PIX\", \"simulatedResult\": \"APPROVED\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.order.id")).longValue();
    }

    private MockHttpServletRequestBuilder asClient(long userId, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", bearer(userId, "CONSUMER")).contentType(MediaType.APPLICATION_JSON);
    }

    private MockHttpServletRequestBuilder asOwner(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", bearer(shop.ownerId(), "STORE")).contentType(MediaType.APPLICATION_JSON);
    }
}
