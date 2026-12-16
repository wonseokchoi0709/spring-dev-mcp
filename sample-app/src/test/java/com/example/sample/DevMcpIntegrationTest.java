package com.example.sample;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DevMcpIntegrationTest {

  @LocalServerPort
  private int port;

  private final HttpClient httpClient = HttpClient.newHttpClient();

  @Test
  void autoConfigurationCapturesNPlusOneAndServesMcpToolsEndToEnd() throws Exception {
    // 1. N+1 이 발생하는 샘플 API 호출
    HttpResponse<String> ordersResponse = httpClient.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/orders"))
            .GET()
            .build(),
        HttpResponse.BodyHandlers.ofString()
    );
    assertThat(ordersResponse.statusCode()).isEqualTo(200);

    // 2. MCP tools/list 호출 검증
    HttpResponse<String> listResponse = postMcp("""
        {"jsonrpc":"2.0","id":1,"method":"tools/list"}
        """);
    assertThat(listResponse.statusCode()).isEqualTo(200);
    assertThat(listResponse.body())
        .contains("getRecentApiTraces")
        .contains("inspectTraceDetail")
        .contains("explainPropertyOrigin")
        .contains("clearTraces");

    // 3. MCP tools/call -> getRecentApiTraces 호출로 N+1 탐지 여부 확인
    HttpResponse<String> tracesResponse = postMcp("""
        {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"getRecentApiTraces","arguments":{"limit":5,"onlySuspected":true}}}
        """);
    assertThat(tracesResponse.statusCode()).isEqualTo(200);
    assertThat(tracesResponse.body())
        .contains("/api/orders")
        .contains("\\\"hasSuspectedNPlusOne\\\":true");

    // 4. MCP tools/call -> explainPropertyOrigin 호출로 설정 출처 조회 확인
    HttpResponse<String> propResponse = postMcp("""
        {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"explainPropertyOrigin","arguments":{"propertyKey":"dev.mcp.base-package"}}}
        """);
    assertThat(propResponse.statusCode()).isEqualTo(200);
    assertThat(propResponse.body())
        .contains("com.example.sample")
        .contains("application.yml");
  }

  private HttpResponse<String> postMcp(String body) throws Exception {
    return httpClient.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/dev-mcp/mcp"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    );
  }
}
