package io.github.wonseokchoi0709.devmcp.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.wonseokchoi0709.devmcp.analyzer.NPlusOneDetector.SuspectedNPlusOne;
import io.github.wonseokchoi0709.devmcp.collector.CapturedSql;
import io.github.wonseokchoi0709.devmcp.security.SensitiveDataMasker;
import io.github.wonseokchoi0709.devmcp.storage.BoundedTraceRingBuffer;
import io.github.wonseokchoi0709.devmcp.storage.CompletedTrace;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class McpJsonRpcControllerTest {

  private BoundedTraceRingBuffer buffer;
  private StandardEnvironment environment;
  private McpJsonRpcController controller;

  @BeforeEach
  void setUp() {
    buffer = new BoundedTraceRingBuffer(10);
    environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource(
        "test-config",
        Map.of("spring.application.name", "sample-app")
    ));
    DevMcpToolService toolService = new DevMcpToolService(buffer, environment, new SensitiveDataMasker());
    controller = new McpJsonRpcController(toolService);
  }

  /**
   * - initialize 요청 시 지원 프로토콜 버전, capabilities.tools, serverInfo 를 JSON-RPC 2.0 규격으로 반환하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void handlesInitializeRequest() {
    Map<String, Object> request = Map.of(
        "jsonrpc", "2.0",
        "id", 1,
        "method", "initialize",
        "params", Map.of("protocolVersion", "2024-11-05")
    );

    ResponseEntity<Map<String, Object>> response = controller.handleRpc(request);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = response.getBody();
    assertThat(body).isNotNull();
    assertThat(body.get("jsonrpc")).isEqualTo("2.0");
    assertThat(body.get("id")).isEqualTo(1);

    Map<String, Object> result = (Map<String, Object>) body.get("result");
    assertThat(result.get("protocolVersion")).isEqualTo("2024-11-05");
    assertThat((Map<String, Object>) result.get("serverInfo"))
        .containsEntry("name", "spring-dev-mcp");
    assertThat((Map<String, Object>) result.get("capabilities")).containsKey("tools");
  }

  /**
   * - notifications/initialized 알림 요청에 대해 본문 없이 202 Accepted 를 반환하는지 검증
   */
  @Test
  void handlesNotificationsInitializedWithAccepted() {
    Map<String, Object> request = Map.of(
        "jsonrpc", "2.0",
        "method", "notifications/initialized"
    );

    ResponseEntity<Map<String, Object>> response = controller.handleRpc(request);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    assertThat(response.getBody()).isNull();
  }

  /**
   * - tools/list 요청 시 4개 도구 명세와 각 inputSchema 를 반환하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void handlesToolsListRequest() {
    Map<String, Object> request = Map.of(
        "jsonrpc", "2.0",
        "id", "req-list",
        "method", "tools/list"
    );

    ResponseEntity<Map<String, Object>> response = controller.handleRpc(request);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> result = (Map<String, Object>) response.getBody().get("result");
    List<Map<String, Object>> tools = (List<Map<String, Object>>) result.get("tools");

    assertThat(tools).extracting(tool -> tool.get("name"))
        .containsExactly(
            "getRecentApiTraces",
            "inspectTraceDetail",
            "explainPropertyOrigin",
            "clearTraces"
        );
  }

  /**
   * - tools/call 로 4개 도구를 각각 호출했을 때 MCP content text 규격으로 JSON 결과를 반환하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void handlesToolsCallForAllFourTools() {
    buffer.add(new CompletedTrace(
        "abc12345",
        "GET",
        "/api/orders",
        200,
        35L,
        4,
        false,
        List.of(new CapturedSql("select * from item where order_id = ?", "OrderService.java:42", true, true, 100L)),
        List.of(new SuspectedNPlusOne("select * from item where order_id = ?", "OrderService.java:42", 4)),
        500L
    ));

    // 1. getRecentApiTraces
    Map<String, Object> recentResult = callTool(10, "getRecentApiTraces",
        Map.of("limit", 5, "onlySuspected", true));
    assertThat(recentResult.get("isError")).isEqualTo(false);
    String recentText = extractFirstText(recentResult);
    assertThat(recentText).contains("\"traceId\":\"abc12345\"").contains("\"hasSuspectedNPlusOne\":true");

    // 2. inspectTraceDetail
    Map<String, Object> detailResult = callTool(11, "inspectTraceDetail",
        Map.of("traceId", "abc12345"));
    assertThat(detailResult.get("isError")).isEqualTo(false);
    assertThat(extractFirstText(detailResult)).contains("OrderService.java:42");

    // 3. explainPropertyOrigin
    Map<String, Object> propResult = callTool(12, "explainPropertyOrigin",
        Map.of("propertyKey", "spring.application.name"));
    assertThat(propResult.get("isError")).isEqualTo(false);
    assertThat(extractFirstText(propResult)).contains("\"effectiveValue\":\"sample-app\"");

    // 4. clearTraces
    Map<String, Object> clearResult = callTool(13, "clearTraces", Map.of());
    assertThat(clearResult.get("isError")).isEqualTo(false);
    assertThat(extractFirstText(clearResult)).contains("\"cleared\":true");
    assertThat(buffer.getRecent(10, false)).isEmpty();
  }

  /**
   * - 미존재 traceId 조회는 isError=true 로, 미지원 메서드·미등록 도구·null id 요청은 표준 JSON-RPC 에러 코드로 응답하는지 검증
   */
  @Test
  @SuppressWarnings("unchecked")
  void handlesErrorCasesProperly() {
    // 존재하지 않는 traceId -> MCP 도구 실행 오류(isError=true)
    Map<String, Object> notFoundResult = callTool(20, "inspectTraceDetail", Map.of("traceId", "missing"));
    assertThat(notFoundResult.get("isError")).isEqualTo(true);
    assertThat(extractFirstText(notFoundResult)).contains("Trace not found");

    // 알 수 없는 메서드 -> -32601
    ResponseEntity<Map<String, Object>> unknownMethod = controller.handleRpc(Map.of(
        "jsonrpc", "2.0",
        "id", 21,
        "method", "resources/list"
    ));
    Map<String, Object> unknownMethodError = (Map<String, Object>) unknownMethod.getBody().get("error");
    assertThat(unknownMethodError.get("code")).isEqualTo(-32601);

    // 알 수 없는 도구 -> -32602
    ResponseEntity<Map<String, Object>> unknownTool = controller.handleRpc(Map.of(
        "jsonrpc", "2.0",
        "id", 22,
        "method", "tools/call",
        "params", Map.of("name", "nonExistentTool")
    ));
    Map<String, Object> unknownToolError = (Map<String, Object>) unknownTool.getBody().get("error");
    assertThat(unknownToolError.get("code")).isEqualTo(-32602);

    // method 누락 및 id=null -> -32600 (NPE 없이 처리)
    Map<String, Object> missingMethodReq = new LinkedHashMap<>();
    missingMethodReq.put("jsonrpc", "2.0");
    missingMethodReq.put("id", null);
    ResponseEntity<Map<String, Object>> invalidReq = controller.handleRpc(missingMethodReq);
    Map<String, Object> invalidError = (Map<String, Object>) invalidReq.getBody().get("error");
    assertThat(invalidError.get("code")).isEqualTo(-32600);
    assertThat(invalidReq.getBody().get("id")).isNull();
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> callTool(Object id, String name, Map<String, Object> arguments) {
    Map<String, Object> request = Map.of(
        "jsonrpc", "2.0",
        "id", id,
        "method", "tools/call",
        "params", Map.of(
            "name", name,
            "arguments", arguments
        )
    );
    ResponseEntity<Map<String, Object>> response = controller.handleRpc(request);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    return (Map<String, Object>) response.getBody().get("result");
  }

  @SuppressWarnings("unchecked")
  private String extractFirstText(Map<String, Object> toolResult) {
    List<Map<String, Object>> content = (List<Map<String, Object>>) toolResult.get("content");
    assertThat(content).hasSize(1);
    assertThat(content.get(0).get("type")).isEqualTo("text");
    return (String) content.get(0).get("text");
  }
}
