package io.github.wonseokchoi0709.devmcp.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LoopbackIpGuardTest {

  private final LoopbackIpGuard guard = new LoopbackIpGuard();

  /**
   * - 127.0.0.1, ::1, 0:0:0:0:0:0:0:1 요청은 /dev-mcp/mcp 접근이 허용되는지 검증
   */
  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "::1", "0:0:0:0:0:0:0:1"})
  void allowsLoopbackAddresses(String remoteAddr) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
    request.setRemoteAddr(remoteAddr);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  /**
   * - X-Forwarded-For 등 프록시 헤더가 루프백으로 위조되어도 remoteAddr 가 외부 IP 면 403 으로 차단하는지 검증
   */
  @Test
  void blocksNonLoopbackAddressEvenWithSpoofedProxyHeaders() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
    request.setRemoteAddr("192.168.0.10");
    request.addHeader("X-Forwarded-For", "127.0.0.1");
    request.addHeader("X-Real-IP", "127.0.0.1");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isFalse();
    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentAsString()).contains("Forbidden");
  }

  /**
   * - contextPath 가 적용된 /dev-mcp 경로에서도 외부 IP 요청을 403 으로 차단하는지 검증
   */
  @Test
  void blocksNonLoopbackAddressWithContextPath() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/app/dev-mcp/mcp");
    request.setContextPath("/app");
    request.setRemoteAddr("10.0.0.5");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isFalse();
    assertThat(response.getStatus()).isEqualTo(403);
  }

  /**
   * - /dev-mcp 외의 일반 API 경로는 외부 IP 요청이라도 차단하지 않고 통과시키는지 검증
   */
  @Test
  void skipsNonDevMcpPaths() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
    request.setRemoteAddr("203.0.113.10");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  /**
   * - 루프백 Origin 헤더가 포함된 로컬 브라우저 요청은 허용되는지 검증
   */
  @ParameterizedTest
  @ValueSource(strings = {
      "http://localhost:3000",
      "https://localhost:8443",
      "http://127.0.0.1:8080",
      "http://[::1]:5173"
  })
  void allowsLoopbackOrigins(String origin) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
    request.setRemoteAddr("127.0.0.1");
    request.addHeader("Origin", origin);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  /**
   * - 루프백 IP 요청이라도 외부 Origin 헤더가 포함되면 브라우저 CSRF/DNS Rebinding 방어를 위해 403 으로 차단하는지 검증
   */
  @ParameterizedTest
  @ValueSource(strings = {
      "https://evil.example",
      "http://localhost.evil.example",
      "null",
      "file:///etc/passwd",
      "not a valid uri"
  })
  void blocksNonLoopbackOriginsEvenFromLoopbackIp(String origin) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/dev-mcp/mcp");
    request.setRemoteAddr("127.0.0.1");
    request.addHeader("Origin", origin);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean(false);
    FilterChain chain = (req, res) -> chainCalled.set(true);

    guard.doFilter(request, response, chain);

    assertThat(chainCalled).isFalse();
    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentAsString()).contains("non-loopback origin");
  }
}
