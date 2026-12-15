package com.example.sample;

import com.example.sample.domain.Order;
import com.example.sample.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OrderService {

  private final OrderRepository orderRepository;

  public OrderService(OrderRepository orderRepository) {
    this.orderRepository = orderRepository;
  }

  /**
   * - 주문 5건 조회 후 루프에서 지연 로딩을 유발해 N+1 쿼리와 호출 줄 번호를 발생시킨다.
   */
  @Transactional(readOnly = true)
  public List<String> getOrdersWithNPlusOne() {
    List<Order> orders = orderRepository.findAll();
    return orders.stream()
        .map(order -> order.getOrderNumber() + " (상품 " + order.getItems().size() + "건)")
        .toList();
  }

  /**
   * - @Transactional 없이 단순 조회를 수행해 transactionActive = false 기록 여부를 확인한다.
   */
  public long countOrdersWithoutTransaction() {
    return orderRepository.count();
  }
}