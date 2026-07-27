package com.devilhai.order_service.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.devilhai.order_service.entity.Order;

public interface OrderRepository extends JpaRepository<Order, Long> {
    List<Order> findByUserIdOrderByCreatedAtDesc(Integer userId);
}