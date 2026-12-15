package com.example.sample;

import com.example.sample.domain.Order;
import com.example.sample.repository.OrderRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SampleDataInitializer implements CommandLineRunner {

  private final OrderRepository orderRepository;

  public SampleDataInitializer(OrderRepository orderRepository) {
    this.orderRepository = orderRepository;
  }

  /**
   * - 기동 시점 초기화 쿼리는 HTTP 요청 밖이므로 SqlCaptureInspector 가 수집하지 않아야 한다.
   */
  @Override
  @Transactional
  public void run(String... args) {
    for (int i = 1; i <= 5; i++) {
      Order order = new Order("ORD-00" + i);
      order.addItem("상품A-" + i, 1);
      order.addItem("상품B-" + i, 2);
      orderRepository.save(order);
    }
  }
}