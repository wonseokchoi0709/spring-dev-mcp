package com.example.sample.domain;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "orders")
public class Order {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String orderNumber;

  @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
  private List<OrderItem> items = new ArrayList<>();

  protected Order() {
  }

  public Order(String orderNumber) {
    this.orderNumber = orderNumber;
  }

  public void addItem(String productName, int quantity) {
    this.items.add(new OrderItem(this, productName, quantity));
  }

  public Long getId() {
    return id;
  }

  public String getOrderNumber() {
    return orderNumber;
  }

  public List<OrderItem> getItems() {
    return items;
  }
}