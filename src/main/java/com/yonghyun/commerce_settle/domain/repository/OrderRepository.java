package com.yonghyun.commerce_settle.domain.repository;

import com.yonghyun.commerce_settle.domain.entity.Order;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, Long> {

	@Query("select distinct o from Order o join fetch o.items order by o.id desc")
	List<Order> findAllWithItems();

	@Query("select distinct o from Order o join fetch o.items where o.id = :id")
	Optional<Order> findByIdWithItems(@Param("id") Long id);
}
