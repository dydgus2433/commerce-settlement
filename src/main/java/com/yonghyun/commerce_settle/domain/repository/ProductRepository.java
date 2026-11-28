package com.yonghyun.commerce_settle.domain.repository;

import com.yonghyun.commerce_settle.domain.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
}
