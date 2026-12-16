package com.example.sample.controller;

import com.example.sample.service.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class OrderController {

  private final OrderService orderService;

  public OrderController(OrderService orderService) {
    this.orderService = orderService;
  }

  @GetMapping("/api/orders")
  public List<String> getOrders() {
    return orderService.getOrdersWithNPlusOne();
  }

  @GetMapping("/api/orders/count")
  public long countOrders() {
    return orderService.countOrdersWithoutTransaction();
  }
}