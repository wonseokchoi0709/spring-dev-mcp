package com.example.sample;

import io.github.sky7214sky72.devmcp.storage.BoundedTraceRingBuffer;
import io.github.sky7214sky72.devmcp.storage.CompletedTrace;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class OrderController {

  private final OrderService orderService;
  private final BoundedTraceRingBuffer ringBuffer;

  public OrderController(OrderService orderService, BoundedTraceRingBuffer ringBuffer) {
    this.orderService = orderService;
    this.ringBuffer = ringBuffer;
  }

  @GetMapping("/api/orders")
  public List<String> getOrders() {
    return orderService.getOrdersWithNPlusOne();
  }

  @GetMapping("/api/orders/count")
  public long countOrders() {
    return orderService.countOrdersWithoutTransaction();
  }

  // 3단계 MCP 컨트롤러 구현 전 임시 조회용 엔드포인트
  @GetMapping("/debug/traces")
  public List<CompletedTrace> getTraces() {
    return ringBuffer.getRecent(10, false);
  }
}