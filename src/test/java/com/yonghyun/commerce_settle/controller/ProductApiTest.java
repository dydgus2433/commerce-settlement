package com.yonghyun.commerce_settle.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.dto.CreateProductRequest;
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
class ProductApiTest {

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
	@DisplayName("상품을 등록하고 단건 조회할 수 있다")
	void createAndGetProduct() throws Exception {
		CreateProductRequest request = new CreateProductRequest("제주 감귤 5kg", 22_000L, TaxType.TAX_FREE);

		MvcResult createResult = mockMvc.perform(post("/api/products")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location", containsString("/api/products/")))
			.andExpect(jsonPath("$.id", notNullValue()))
			.andExpect(jsonPath("$.name").value("제주 감귤 5kg"))
			.andExpect(jsonPath("$.price").value(22_000))
			.andExpect(jsonPath("$.taxType").value("TAX_FREE"))
			.andExpect(jsonPath("$.createdAt", notNullValue()))
			.andReturn();

		JsonNode body = objectMapper.readTree(createResult.getResponse().getContentAsString());
		long productId = body.get("id").asLong();

		mockMvc.perform(get("/api/products/{id}", productId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(productId))
			.andExpect(jsonPath("$.name").value("제주 감귤 5kg"))
			.andExpect(jsonPath("$.price").value(22_000))
			.andExpect(jsonPath("$.taxType").value("TAX_FREE"));
	}

	@Test
	@DisplayName("상품 등록 시 필수값 누락 또는 0 이하 가격은 400 Bad Request를 반환한다")
	void createProductValidationFailureReturns400() throws Exception {
		String invalidBody = """
			{
				"name": "",
				"price": 0,
				"taxType": null
			}
			""";

		mockMvc.perform(post("/api/products")
				.contentType(MediaType.APPLICATION_JSON)
				.content(invalidBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors").isNotEmpty());
	}

	@Test
	@DisplayName("잘못된 과세구분 값으로 상품 등록 시 400 Bad Request를 반환한다")
	void createProductWithInvalidTaxTypeReturns400() throws Exception {
		String invalidBody = """
			{
				"name": "테스트 상품",
				"price": 10000,
				"taxType": "UNKNOWN"
			}
			""";

		mockMvc.perform(post("/api/products")
				.contentType(MediaType.APPLICATION_JSON)
				.content(invalidBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	@DisplayName("존재하지 않는 상품 단건 조회는 404 Not Found를 반환한다")
	void getNonExistentProductReturns404() throws Exception {
		mockMvc.perform(get("/api/products/{id}", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.message", containsString("999999")));
	}
}
