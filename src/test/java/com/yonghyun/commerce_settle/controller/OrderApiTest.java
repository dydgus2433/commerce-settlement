package com.yonghyun.commerce_settle.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.dto.CreateOrderItemRequest;
import com.yonghyun.commerce_settle.dto.CreateOrderRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class OrderApiTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void setUp() {
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	@DisplayName("주문을 생성하고 단건 조회 시 스냅샷 정보와 총액이 반환된다")
	void createAndGetOrder() throws Exception {
		Product keyboard = productRepository.save(new Product("무선 키보드", 89_000L, TaxType.TAXABLE));
		Product book = productRepository.save(new Product("스프링 입문", 28_000L, TaxType.TAX_FREE));

		CreateOrderRequest request = new CreateOrderRequest(List.of(
			new CreateOrderItemRequest(keyboard.getId(), 1),
			new CreateOrderItemRequest(book.getId(), 2)
		));

		MvcResult createResult = mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", containsString("/api/orders/")))
			.andExpect(jsonPath("$.id", notNullValue()))
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.totalAmount").value(145_000))
			// 과세 89,000원 → vat = round(89000/11 = 8090.90...) = 8,091원, supply = 80,909원 / 면세 56,000원
			.andExpect(jsonPath("$.taxableAmount").value(89_000))
			.andExpect(jsonPath("$.taxableSupplyAmount").value(80_909))
			.andExpect(jsonPath("$.taxableVatAmount").value(8_091))
			.andExpect(jsonPath("$.taxFreeAmount").value(56_000))
			.andExpect(jsonPath("$.orderedAt", notNullValue()))
			.andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.items[0].productName").value("무선 키보드"))
			.andExpect(jsonPath("$.items[0].unitPrice").value(89_000))
			.andExpect(jsonPath("$.items[0].taxType").value("TAXABLE"))
			.andExpect(jsonPath("$.items[0].quantity").value(1))
			.andExpect(jsonPath("$.items[0].lineAmount").value(89_000))
			.andExpect(jsonPath("$.items[1].productName").value("스프링 입문"))
			.andExpect(jsonPath("$.items[1].unitPrice").value(28_000))
			.andExpect(jsonPath("$.items[1].taxType").value("TAX_FREE"))
			.andExpect(jsonPath("$.items[1].quantity").value(2))
			.andExpect(jsonPath("$.items[1].lineAmount").value(56_000))
			.andReturn();

		JsonNode body = objectMapper.readTree(createResult.getResponse().getContentAsString());
		long orderId = body.get("id").asLong();

		// 상품 가격·이름 변경 후에도 주문 조회 응답은 기존 스냅샷을 유지
		keyboard.changePrice(99_000L);
		keyboard.changeName("무선 키보드 프로");
		productRepository.saveAndFlush(keyboard);

		mockMvc.perform(get("/api/orders/{id}", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(orderId))
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.totalAmount").value(145_000))
			.andExpect(jsonPath("$.taxableAmount").value(89_000))
			.andExpect(jsonPath("$.taxableSupplyAmount").value(80_909))
			.andExpect(jsonPath("$.taxableVatAmount").value(8_091))
			.andExpect(jsonPath("$.taxFreeAmount").value(56_000))
			.andExpect(jsonPath("$.items[0].productName").value("무선 키보드"))
			.andExpect(jsonPath("$.items[0].unitPrice").value(89_000));
	}

	@Test
	@DisplayName("주문 목록을 조회하면 모든 주문과 주문상품이 정상 반환된다")
	void getOrders() throws Exception {
		Product item1 = productRepository.save(new Product("에스프레소 머신", 250_000L, TaxType.TAXABLE));
		Product item2 = productRepository.save(new Product("유기농 사과", 15_000L, TaxType.TAX_FREE));

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(new CreateOrderRequest(List.of(
					new CreateOrderItemRequest(item1.getId(), 1)
				)))))
			.andExpect(status().isCreated());

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(new CreateOrderRequest(List.of(
					new CreateOrderItemRequest(item1.getId(), 1),
					new CreateOrderItemRequest(item2.getId(), 3)
				)))))
			.andExpect(status().isCreated());

		mockMvc.perform(get("/api/orders"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].totalAmount").value(295_000))
			.andExpect(jsonPath("$[0].items", hasSize(2)))
			.andExpect(jsonPath("$[1].totalAmount").value(250_000))
			.andExpect(jsonPath("$[1].items", hasSize(1)));
	}

	@Test
	@DisplayName("빈 주문상품 목록으로 주문 생성 시 400 Bad Request를 반환한다")
	void createOrderWithEmptyItemsReturns400() throws Exception {
		String body = """
			{
				"items": []
			}
			""";

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors[0].field").value("items"));
	}

	@Test
	@DisplayName("수량이 0 이하이면 주문 생성 시 400 Bad Request를 반환한다")
	void createOrderWithNonPositiveQuantityReturns400() throws Exception {
		Product product = productRepository.save(new Product("마우스패드", 9_000L, TaxType.TAXABLE));

		CreateOrderRequest request = new CreateOrderRequest(List.of(
			new CreateOrderItemRequest(product.getId(), 0)
		));

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors[0].field").value("items[0].quantity"));
	}

	@Test
	@DisplayName("존재하지 않는 상품 ID로 주문 생성 시 400 Bad Request를 반환한다")
	void createOrderWithNonExistentProductReturns400() throws Exception {
		CreateOrderRequest request = new CreateOrderRequest(List.of(
			new CreateOrderItemRequest(999_999L, 2)
		));

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("999999")));
	}

	@Test
	@DisplayName("필수 필드가 누락된 주문 생성 요청은 400 Bad Request를 반환한다")
	void createOrderWithMissingFieldsReturns400() throws Exception {
		String body = """
			{
				"items": [
					{
						"productId": 1
					}
				]
			}
			""";

		mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors[0].field").value("items[0].quantity"));
	}

	@Test
	@DisplayName("존재하지 않는 주문 단건 조회는 404 Not Found를 반환한다")
	void getNonExistentOrderReturns404() throws Exception {
		mockMvc.perform(get("/api/orders/{id}", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.message", containsString("999999")));
	}
}
