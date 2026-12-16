package io.github.sky7214sky72.devmcp.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
   * - 루프백 주소가 아니면 403 Forbidden 을 반환하고 필터 체인 진행을 즉시 중단한다.
   */
  @Override
  protected void doFilterInternal(@NonNull HttpServletRequest request,
      @NonNull HttpServletResponse response,
      @NonNull FilterChain filterChain) throws ServletException, IOException {
    if (!isLoopbackAddress(request.getRemoteAddr())) {
      response.setStatus(HttpServletResponse.SC_FORBIDDEN);
      response.setCharacterEncoding(StandardCharsets.UTF_8.name());
      response.setContentType("application/json");
      response.getWriter().write("{\"error\":\"Forbidden: loopback access only\"}");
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

  private String extractApplicationPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
      return uri.substring(contextPath.length());
    }
    return uri;
  }
}
