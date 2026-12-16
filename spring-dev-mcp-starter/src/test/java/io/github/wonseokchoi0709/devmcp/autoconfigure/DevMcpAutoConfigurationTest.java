package io.github.wonseokchoi0709.devmcp.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.wonseokchoi0709.devmcp.collector.RequestTraceContext;
import io.github.wonseokchoi0709.devmcp.collector.SqlCaptureInspector;
import io.github.wonseokchoi0709.devmcp.mcp.DevMcpToolService;
import io.github.wonseokchoi0709.devmcp.mcp.McpJsonRpcController;
import io.github.wonseokchoi0709.devmcp.security.LoopbackIpGuard;
import io.github.wonseokchoi0709.devmcp.security.SensitiveDataMasker;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

class DevMcpAutoConfigurationTest {

  private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(DevMcpAutoConfiguration.class));

  @Test
  void disabledByDefaultWhenPropertyIsMissing() {
    contextRunner.run(context -> {
      assertThat(context).doesNotHaveBean(BoundedTraceRingBuffer.class);
      assertThat(context).doesNotHaveBean(SensitiveDataMasker.class);
      assertThat(context).doesNotHaveBean(DevMcpToolService.class);
      assertThat(context).doesNotHaveBean(McpJsonRpcController.class);
      assertThat(context).doesNotHaveBean("devMcpRouterFunction");
      assertThat(context).doesNotHaveBean("devMcpLoopbackIpGuardFilter");
      assertThat(context).doesNotHaveBean("devMcpRequestTraceFilter");
      assertThat(context).doesNotHaveBean("devMcpStatementInspectorPostProcessor");
    });
  }

  @Test
  void disabledWhenPropertyIsFalse() {
    contextRunner
        .withPropertyValues("dev.mcp.enabled=false")
        .run(context -> {
          assertThat(context).doesNotHaveBean(BoundedTraceRingBuffer.class);
          assertThat(context).doesNotHaveBean(McpJsonRpcController.class);
        });
  }

  @Test
  void registersAllBeansAndBindsPropertiesWhenEnabled() {
    contextRunner
        .withPropertyValues(
            "dev.mcp.enabled=true",
            "dev.mcp.base-package=com.example.sample",
            "dev.mcp.max-traces=30",
            "dev.mcp.max-sql-per-request=150",
            "dev.mcp.n-plus-one-threshold=4"
        )
        .run(context -> {
          assertThat(context).hasSingleBean(DevMcpProperties.class);
          assertThat(context).hasSingleBean(BoundedTraceRingBuffer.class);
          assertThat(context).hasSingleBean(SensitiveDataMasker.class);
          assertThat(context).hasSingleBean(DevMcpToolService.class);
          assertThat(context).hasSingleBean(McpJsonRpcController.class);
          assertThat(context).hasBean("devMcpRouterFunction");
          assertThat(McpJsonRpcController.class.isAnnotationPresent(RestController.class)).isFalse();
          assertThat(McpJsonRpcController.class.isAnnotationPresent(Controller.class)).isFalse();
          assertThat(context).hasBean("devMcpStatementInspectorPostProcessor");

          DevMcpProperties props = context.getBean(DevMcpProperties.class);
          assertThat(props.isEnabled()).isTrue();
          assertThat(props.getBasePackage()).isEqualTo("com.example.sample");
          assertThat(props.getMaxTraces()).isEqualTo(30);
          assertThat(props.getMaxSqlPerRequest()).isEqualTo(150);
          assertThat(props.getNPlusOneThreshold()).isEqualTo(4);

          FilterRegistrationBean<?> guardFilter =
              context.getBean("devMcpLoopbackIpGuardFilter", FilterRegistrationBean.class);
          assertThat(guardFilter.getFilter()).isInstanceOf(LoopbackIpGuard.class);
          assertThat(guardFilter.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);

          FilterRegistrationBean<?> traceFilter =
              context.getBean("devMcpRequestTraceFilter", FilterRegistrationBean.class);
          assertThat(traceFilter.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE + 1);
        });
  }

  @Test
  void chainsExistingStatementInspectorWithoutOverwriting() {
    AtomicBoolean delegateCalled = new AtomicBoolean(false);
    StatementInspector existing = sql -> {
      delegateCalled.set(true);
      return sql + " /* existing */";
    };

    Map<String, Object> jpaProperties = new HashMap<>();
    jpaProperties.put(DevMcpAutoConfiguration.STATEMENT_INSPECTOR_PROPERTY, existing);

    DevMcpAutoConfiguration.StatementInspectorBeanPostProcessor processor =
        new DevMcpAutoConfiguration.StatementInspectorBeanPostProcessor("com.example.sample");

    // AbstractEntityManagerFactoryBean 이 컴파일 클래스패스에 없어도 동작하므로 리플렉션 대상 메서드를 직접 검증
    FakeJpaPropertyHolder holder = new FakeJpaPropertyHolder(jpaProperties);
    // 실제 EMF 빈이 아닌 일반 빈은 건드리지 않는다.
    processor.postProcessBeforeInitialization(holder, "notAnEmfBean");
    assertThat(jpaProperties.get(DevMcpAutoConfiguration.STATEMENT_INSPECTOR_PROPERTY))
        .isSameAs(existing);

    // SqlCaptureInspector 가 기존 인스펙터를 delegate 로 감싸서 실행하는지 확인
    SqlCaptureInspector chained = new SqlCaptureInspector("com.example.sample", existing);
    RequestTraceContext.start("GET", "/api/orders", 10);
    try {
      String inspected = chained.inspect("select 1");
      assertThat(delegateCalled.get()).isTrue();
      assertThat(inspected).isEqualTo("select 1 /* existing */");
      assertThat(RequestTraceContext.current().getQueries()).hasSize(1);
      assertThat(RequestTraceContext.current().getQueries().get(0).sql())
          .isEqualTo("select 1 /* existing */");
    } finally {
      RequestTraceContext.clear();
    }
  }

  static class FakeJpaPropertyHolder {
    private final Map<String, Object> map;

    FakeJpaPropertyHolder(Map<String, Object> map) {
      this.map = map;
    }

    public Map<String, Object> getJpaPropertyMap() {
      return map;
    }
  }
}
