package io.github.wonseokchoi0709.devmcp.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;

class DevMcpSecurityAutoConfigurationTest {

  private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(
          DevMcpAutoConfiguration.class,
          DevMcpSecurityAutoConfiguration.class
      ));

  /**
   * - dev.mcp.enabled 가 켜지지 않으면 전용 SecurityFilterChain 도 등록되지 않는지 검증
   */
  @Test
  void doesNotRegisterSecurityChainWhenDevMcpDisabled() {
    contextRunner
        .withUserConfiguration(HostStrictSecurityConfig.class)
        .run(context -> assertThat(context).doesNotHaveBean("devMcpSecurityFilterChain"));
  }

  /**
   * - dev.mcp.security-auto-permit=false 설정 시 전용 SecurityFilterChain 등록을 끌 수 있는지 검증
   */
  @Test
  void doesNotRegisterSecurityChainWhenAutoPermitDisabled() {
    contextRunner
        .withUserConfiguration(HostStrictSecurityConfig.class)
        .withPropertyValues(
            "dev.mcp.enabled=true",
            "dev.mcp.security-auto-permit=false"
        )
        .run(context -> assertThat(context).doesNotHaveBean("devMcpSecurityFilterChain"));
  }

  /**
   * - Spring Security 가 클래스패스에 없는 호스트 앱에서도 오류 없이 기본 자동 설정이 동작하는지 검증
   */
  @Test
  void loadsCleanlyWithoutSpringSecurityOnClasspath() {
    contextRunner
        .withClassLoader(new FilteredClassLoader(SecurityFilterChain.class, HttpSecurity.class))
        .withPropertyValues("dev.mcp.enabled=true")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasBean("mcpJsonRpcController");
          assertThat(context).doesNotHaveBean("devMcpSecurityFilterChain");
        });
  }

  /**
   * - 호스트 앱이 모든 경로를 401 로 차단하더라도 /dev-mcp/mcp 는 루프백 요청만 통과시키고
   *   외부 IP·외부 Origin 은 403 으로 막으며, 일반 호스트 API 는 기존 401 정책을 그대로 유지하는지 검증
   */
  @Test
  void bypassesHostAuthForLoopbackDevMcpWhilePreservingHostSecurity() {
    contextRunner
        .withUserConfiguration(HostStrictSecurityConfig.class)
        .withPropertyValues("dev.mcp.enabled=true")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasBean("devMcpSecurityFilterChain");

          Filter springSecurityFilterChain =
              context.getBean("springSecurityFilterChain", FilterChainProxy.class);

          // 1) 127.0.0.1 에서 POST /dev-mcp/mcp 요청 -> 401 없이 통과
          MockHttpServletRequest loopbackMcp = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
          loopbackMcp.setRemoteAddr("127.0.0.1");
          MockHttpServletResponse loopbackMcpRes = new MockHttpServletResponse();
          AtomicBoolean loopbackPassed = new AtomicBoolean(false);
          FilterChain passChain = (req, res) -> loopbackPassed.set(true);

          springSecurityFilterChain.doFilter(loopbackMcp, loopbackMcpRes, passChain);
          assertThat(loopbackPassed).isTrue();
          assertThat(loopbackMcpRes.getStatus()).isEqualTo(200);

          // 2) 외부 IP 에서 POST /dev-mcp/mcp 요청 -> SecurityFilterChain 내부 LoopbackIpGuard 가 403 차단
          MockHttpServletRequest remoteMcp = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
          remoteMcp.setRemoteAddr("192.168.0.10");
          MockHttpServletResponse remoteMcpRes = new MockHttpServletResponse();
          AtomicBoolean remotePassed = new AtomicBoolean(false);

          springSecurityFilterChain.doFilter(remoteMcp, remoteMcpRes,
              (req, res) -> remotePassed.set(true));
          assertThat(remotePassed).isFalse();
          assertThat(remoteMcpRes.getStatus()).isEqualTo(403);

          // 3) 루프백 IP + 외부 Origin 헤더 -> 403 차단
          MockHttpServletRequest evilOriginMcp = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
          evilOriginMcp.setRemoteAddr("127.0.0.1");
          evilOriginMcp.addHeader("Origin", "https://evil.example");
          MockHttpServletResponse evilOriginRes = new MockHttpServletResponse();
          AtomicBoolean evilOriginPassed = new AtomicBoolean(false);

          springSecurityFilterChain.doFilter(evilOriginMcp, evilOriginRes,
              (req, res) -> evilOriginPassed.set(true));
          assertThat(evilOriginPassed).isFalse();
          assertThat(evilOriginRes.getStatus()).isEqualTo(403);

          // 4) 일반 호스트 API 요청 -> 호스트 앱의 기존 401 보안 정책 그대로 유지
          MockHttpServletRequest hostApi = new MockHttpServletRequest("GET", "/api/private");
          hostApi.setRemoteAddr("127.0.0.1");
          MockHttpServletResponse hostApiRes = new MockHttpServletResponse();
          AtomicBoolean hostApiPassed = new AtomicBoolean(false);

          springSecurityFilterChain.doFilter(hostApi, hostApiRes,
              (req, res) -> hostApiPassed.set(true));
          assertThat(hostApiPassed).isFalse();
          assertThat(hostApiRes.getStatus()).isEqualTo(401);
        });
  }

  @Configuration
  @EnableWebSecurity
  static class HostStrictSecurityConfig {

    @Bean
    SecurityFilterChain hostSecurityFilterChain(HttpSecurity http) throws Exception {
      return http
          .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
          .exceptionHandling(ex -> ex.authenticationEntryPoint((req, res, authEx) ->
              res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized")))
          .build();
    }
  }
}
