package com.example.sample.service;

import com.example.sample.domain.Order;
import com.example.sample.repository.OrderRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

  private final OrderRepository orderRepository;
  private final EntityManager entityManager;

  public OrderService(OrderRepository orderRepository, EntityManager entityManager) {
    this.orderRepository = orderRepository;
    this.entityManager = entityManager;
  }

  /** - 주문 5건 조회 후 루프에서 지연 로딩을 유발해 N+1 쿼리와 호출 줄 번호를 발생시킨다. */
  @Transactional(readOnly = true)
  public List<String> getOrdersWithNPlusOne() {
    List<Order> orders = orderRepository.findAll();
    return orders.stream()
        .map(order -> order.getOrderNumber() + " (상품 " + order.getItems().size() + "건)")
        .toList();
  }

  /**
   * - @Transactional 없이 EntityManager로 직접 조회해 transactionActive = false 기록 여부를 확인한다.
   */
  public long countOrdersWithoutTransaction() {
    return entityManager.createQuery("select count(o) from Order o", Long.class).getSingleResult();
  }
}