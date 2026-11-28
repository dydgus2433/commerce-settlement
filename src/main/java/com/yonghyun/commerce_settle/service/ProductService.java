package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.dto.CreateProductRequest;
import com.yonghyun.commerce_settle.dto.ProductResponse;
import com.yonghyun.commerce_settle.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {

	private final ProductRepository productRepository;

	@Transactional
	public ProductResponse createProduct(CreateProductRequest request) {
		Product product = new Product(request.name(), request.price(), request.taxType());
		Product saved = productRepository.save(product);
		return ProductResponse.from(saved);
	}

	public ProductResponse getProduct(Long id) {
		Product product = productRepository.findById(id)
			.orElseThrow(() -> new ResourceNotFoundException("상품을 찾을 수 없습니다. id=" + id));
		return ProductResponse.from(product);
	}
}
