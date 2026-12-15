package com.example.sample.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "order_items")
public class OrderItem {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "order_id")
  private Order order;

  private String productName;
  private int quantity;

  protected OrderItem() {
  }

  public OrderItem(Order order, String productName, int quantity) {
    this.order = order;
    this.productName = productName;
    this.quantity = quantity;
  }

  public Long getId() {
    return id;
  }

  public String getProductName() {
    return productName;
  }

  public int getQuantity() {
    return quantity;
  }
}