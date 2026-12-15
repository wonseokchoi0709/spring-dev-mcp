package com.example.sample;

import io.github.sky7214sky72.devmcp.collector.RequestTraceFilter;
import io.github.sky7214sky72.devmcp.collector.SqlCaptureInspector;
import io.github.sky7214sky72.devmcp.storage.BoundedTraceRingBuffer;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class TempDevMcpConfig {

  @Bean
  public BoundedTraceRingBuffer boundedTraceRingBuffer() {
    return new BoundedTraceRingBuffer(50);
  }

  @Bean
  public FilterRegistrationBean<RequestTraceFilter> requestTraceFilter(BoundedTraceRingBuffer ringBuffer) {
    FilterRegistrationBean<RequestTraceFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new RequestTraceFilter(ringBuffer, 200, 3));
    registration.addUrlPatterns("/*");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  /**
   * - Hibernate 설정 맵에 이미 StatementInspector 가 등록되어 있으면 delegate 로 감싸서 등록한다.
   */
  @Bean
  public HibernatePropertiesCustomizer sqlCaptureHibernateCustomizer() {
    return hibernateProperties -> {
      Object existing = hibernateProperties.get("hibernate.session_factory.statement_inspector");
      StatementInspector delegate = (existing instanceof StatementInspector inspector) ? inspector : null;
      hibernateProperties.put(
          "hibernate.session_factory.statement_inspector",
          new SqlCaptureInspector("com.example.sample", delegate)
      );
    };
  }
}