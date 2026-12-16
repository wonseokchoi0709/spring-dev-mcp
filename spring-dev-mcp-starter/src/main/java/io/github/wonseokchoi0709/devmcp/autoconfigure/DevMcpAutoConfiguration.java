package io.github.wonseokchoi0709.devmcp.autoconfigure;

import io.github.wonseokchoi0709.devmcp.collector.RequestTraceFilter;
import io.github.wonseokchoi0709.devmcp.collector.SqlCaptureInspector;
import io.github.wonseokchoi0709.devmcp.mcp.DevMcpToolService;
import io.github.wonseokchoi0709.devmcp.mcp.McpJsonRpcController;
import io.github.wonseokchoi0709.devmcp.security.LoopbackIpGuard;
import io.github.wonseokchoi0709.devmcp.security.SensitiveDataMasker;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import java.lang.reflect.Method;
import java.util.Map;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "dev.mcp", name = "enabled", havingValue = "true", matchIfMissing = false)
@EnableConfigurationProperties(DevMcpProperties.class)
public class DevMcpAutoConfiguration {

  static final String STATEMENT_INSPECTOR_PROPERTY = "hibernate.session_factory.statement_inspector";
  private static final String ABSTRACT_EMF_BEAN_CLASS =
      "org.springframework.orm.jpa.AbstractEntityManagerFactoryBean";

  /**
   * - 고정 크기 API 실행 기록 저장소(BoundedTraceRingBuffer)를 빈으로 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean
  public BoundedTraceRingBuffer boundedTraceRingBuffer(DevMcpProperties properties) {
    return new BoundedTraceRingBuffer(properties.getMaxTraces());
  }

  /**
   * - 설정값 조회 시 비밀번호·토큰·JDBC URL 민감정보를 가리는 마스커를 빈으로 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean
  public SensitiveDataMasker sensitiveDataMasker() {
    return new SensitiveDataMasker();
  }

  /**
   * - AI 에이전트가 호출할 4개 디버깅 도구 서비스를 빈으로 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean
  public DevMcpToolService devMcpToolService(
      BoundedTraceRingBuffer traceBuffer,
      ConfigurableEnvironment environment,
      SensitiveDataMasker sensitiveDataMasker) {
    return new DevMcpToolService(traceBuffer, environment, sensitiveDataMasker);
  }

  /**
   * - MCP JSON-RPC 2.0 요청 처리기를 빈으로 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean
  public McpJsonRpcController mcpJsonRpcController(DevMcpToolService toolService) {
    return new McpJsonRpcController(toolService);
  }

  /**
   * - POST /dev-mcp/mcp 라우팅을 @RestController 대신 함수형 RouterFunction 으로 등록한다.
   * - 호스트 앱의 Swagger/OpenAPI 문서에 내부 디버깅 엔드포인트가 노출되지 않으며 ResponseBodyAdvice 간섭도 방지한다.
   */
  @Bean
  @ConditionalOnMissingBean(name = "devMcpRouterFunction")
  public RouterFunction<ServerResponse> devMcpRouterFunction(McpJsonRpcController controller) {
    return RouterFunctions.route()
        .POST("/dev-mcp/mcp", request -> {
          @SuppressWarnings("unchecked")
          Map<String, Object> body = request.body(Map.class);
          ResponseEntity<Map<String, Object>> response = controller.handleRpc(body);
          if (response.getBody() == null) {
            return ServerResponse.status(response.getStatusCode()).build();
          }
          return ServerResponse.status(response.getStatusCode())
              .contentType(MediaType.APPLICATION_JSON)
              .body(response.getBody());
        })
        .build();
  }

  /**
   * - /dev-mcp/** 경로의 외부 네트워크 접근을 가장 먼저 차단하는 루프백 보안 필터를 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean(name = "devMcpLoopbackIpGuardFilter")
  public FilterRegistrationBean<LoopbackIpGuard> devMcpLoopbackIpGuardFilter() {
    FilterRegistrationBean<LoopbackIpGuard> registration = new FilterRegistrationBean<>();
    registration.setFilter(new LoopbackIpGuard());
    registration.addUrlPatterns("/*");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  /**
   * - HTTP 요청 단위로 SQL 실행 기록과 N+1 탐지 결과를 수집하는 추적 필터를 등록한다.
   */
  @Bean
  @ConditionalOnMissingBean(name = "devMcpRequestTraceFilter")
  public FilterRegistrationBean<RequestTraceFilter> devMcpRequestTraceFilter(
      BoundedTraceRingBuffer traceBuffer,
      DevMcpProperties properties) {
    FilterRegistrationBean<RequestTraceFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new RequestTraceFilter(
        traceBuffer,
        properties.getMaxSqlPerRequest(),
        properties.getNPlusOneThreshold()
    ));
    registration.addUrlPatterns("/*");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    return registration;
  }

  /**
   * - JPA EntityManagerFactoryBean 초기화 직전에 jpaPropertyMap 에 SqlCaptureInspector 를 체이닝 등록한다.
   * - Spring Boot 3.x/4.x 간 HibernatePropertiesCustomizer 패키지 차이를 피하기 위해 BeanPostProcessor 를 사용한다.
   * - 호스트 앱에 기존 StatementInspector 가 이미 등록되어 있으면 덮어쓰지 않고 delegate 로 감싸서 실행한다.
   */
  @Bean
  @ConditionalOnClass(name = "org.hibernate.resource.jdbc.spi.StatementInspector")
  @ConditionalOnMissingBean(name = "devMcpStatementInspectorPostProcessor")
  public static BeanPostProcessor devMcpStatementInspectorPostProcessor(Environment environment) {
    String basePackage = environment.getProperty("dev.mcp.base-package", "");
    return new StatementInspectorBeanPostProcessor(basePackage);
  }

  static class StatementInspectorBeanPostProcessor implements BeanPostProcessor {

    private final String basePackage;

    StatementInspectorBeanPostProcessor(String basePackage) {
      this.basePackage = basePackage;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
      if (isEntityManagerFactoryBean(bean.getClass())) {
        attachStatementInspector(bean);
      }
      return bean;
    }

    @SuppressWarnings("unchecked")
    private void attachStatementInspector(Object emfBean) {
      try {
        Method getJpaPropertyMap = emfBean.getClass().getMethod("getJpaPropertyMap");
        Object mapObj = getJpaPropertyMap.invoke(emfBean);
        if (!(mapObj instanceof Map<?, ?> rawMap)) {
          return;
        }
        Map<String, Object> jpaProperties = (Map<String, Object>) rawMap;
        Object existing = jpaProperties.get(STATEMENT_INSPECTOR_PROPERTY);
        if (existing instanceof SqlCaptureInspector) {
          return;
        }
        StatementInspector delegate = resolveDelegate(existing);
        jpaProperties.put(
            STATEMENT_INSPECTOR_PROPERTY,
            new SqlCaptureInspector(basePackage, delegate)
        );
      } catch (ReflectiveOperationException ignored) {
        // JPA 프로퍼티 맵을 지원하지 않는 커스텀 빈이면 조용히 건너뛴다.
      }
    }

    private StatementInspector resolveDelegate(Object existing) {
      if (existing instanceof StatementInspector inspector) {
        return inspector;
      }
      if (existing instanceof Class<?> clazz && StatementInspector.class.isAssignableFrom(clazz)) {
        return instantiateInspector(clazz);
      }
      if (existing instanceof String className && !className.isBlank()) {
        try {
          Class<?> clazz = Class.forName(className.trim());
          if (StatementInspector.class.isAssignableFrom(clazz)) {
            return instantiateInspector(clazz);
          }
        } catch (ClassNotFoundException ignored) {
          return null;
        }
      }
      return null;
    }

    private StatementInspector instantiateInspector(Class<?> clazz) {
      try {
        return (StatementInspector) clazz.getDeclaredConstructor().newInstance();
      } catch (ReflectiveOperationException ignored) {
        return null;
      }
    }

    private boolean isEntityManagerFactoryBean(Class<?> type) {
      Class<?> current = type;
      while (current != null && current != Object.class) {
        if (ABSTRACT_EMF_BEAN_CLASS.equals(current.getName())) {
          return true;
        }
        current = current.getSuperclass();
      }
      return false;
    }
  }
}
