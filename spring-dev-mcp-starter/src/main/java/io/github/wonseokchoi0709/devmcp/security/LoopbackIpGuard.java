package io.github.wonseokchoi0709.devmcp.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

public class LoopbackIpGuard extends OncePerRequestFilter {

  private static final String DEV_MCP_PREFIX = "/dev-mcp";
  private static final Set<String> ALLOWED_LOOPBACK_ADDRESSES = Set.of(
      "127.0.0.1",
      "::1",
      "0:0:0:0:0:0:0:1"
  );
  private static final Set<String> ALLOWED_ORIGIN_HOSTS = Set.of(
      "localhost",
      "127.0.0.1",
      "[::1]",
      "::1"
  );

  /**
   * - /dev-mcp 및 하위 경로 요청만 검사 대상으로 삼고 나머지 일반 API 요청은 통과시킨다.
   */
  @Override
  protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
    String path = extractApplicationPath(request);
    return !(path.equals(DEV_MCP_PREFIX) || path.startsWith(DEV_MCP_PREFIX + "/"));
  }

  /**
   * - X-Forwarded-For 등 프록시 헤더를 무시하고 request.getRemoteAddr() 만 검사한다.
   * - 브라우저 기반 Cross-Site/DNS Rebinding 공격을 막기 위해 Origin 헤더가 있으면 루프백 출처만 허용한다.
   * - 조건을 위반하면 403 Forbidden 을 반환하고 필터 체인 진행을 즉시 중단한다.
   */
  @Override
  protected void doFilterInternal(@NonNull HttpServletRequest request,
      @NonNull HttpServletResponse response,
      @NonNull FilterChain filterChain) throws ServletException, IOException {
    if (!isLoopbackAddress(request.getRemoteAddr())) {
      writeForbidden(response, "{\"error\":\"Forbidden: loopback access only\"}");
      return;
    }
    if (!isAllowedOrigin(request.getHeader("Origin"))) {
      writeForbidden(response, "{\"error\":\"Forbidden: non-loopback origin\"}");
      return;
    }
    filterChain.doFilter(request, response);
  }

  /**
   * - 전달된 IP 문자열이 허용된 루프백 주소(127.0.0.1, ::1, 0:0:0:0:0:0:0:1)인지 확인한다.
   */
  public boolean isLoopbackAddress(String remoteAddr) {
    if (remoteAddr == null) {
      return false;
    }
    return ALLOWED_LOOPBACK_ADDRESSES.contains(remoteAddr.trim());
  }

  /**
   * - Origin 헤더가 없으면(CLI/Desktop MCP 클라이언트 등) 허용한다.
   * - Origin 헤더가 존재하면 http/https 스킴의 루프백 호스트(localhost, 127.0.0.1, [::1])만 허용한다.
   */
  public boolean isAllowedOrigin(String origin) {
    if (origin == null || origin.isBlank()) {
      return true;
    }
    try {
      URI uri = URI.create(origin.trim());
      String scheme = uri.getScheme();
      String host = uri.getHost();
      if (scheme == null || host == null) {
        return false;
      }
      String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
      if (!normalizedScheme.equals("http") && !normalizedScheme.equals("https")) {
        return false;
      }
      return ALLOWED_ORIGIN_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private void writeForbidden(HttpServletResponse response, String body) throws IOException {
    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType("application/json");
    response.getWriter().write(body);
  }

  private String extractApplicationPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
      return uri.substring(contextPath.length());
    }
    return uri;
  }
}
