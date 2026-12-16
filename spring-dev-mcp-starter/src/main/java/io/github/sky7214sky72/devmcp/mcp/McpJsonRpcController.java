package io.github.sky7214sky72.devmcp.mcp;

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class McpJsonRpcController {

  private static final String JSONRPC_VERSION = "2.0";
  private static final String DEFAULT_PROTOCOL_VERSION = "2025-03-26";
  private static final Set<String> SUPPORTED_PROTOCOL_VERSIONS = Set.of(
      "2024-11-05",
      "2025-03-26",
      "2025-06-18"
  );
  private static final String SERVER_NAME = "spring-dev-mcp";
  private static final String SERVER_VERSION = "0.1.0";

  private static final int ERROR_INVALID_REQUEST = -32600;
  private static final int ERROR_METHOD_NOT_FOUND = -32601;
  private static final int ERROR_INVALID_PARAMS = -32602;
  private static final int ERROR_INTERNAL_ERROR = -32603;

  private final DevMcpToolService toolService;

  public McpJsonRpcController(DevMcpToolService toolService) {
    this.toolService = Objects.requireNonNull(toolService, "toolService must not be null");
  }

  /**
   * - POST /dev-mcp/mcp 로 들어오는 MCP JSON-RPC 2.0 요청을 메서드별로 분기 처리한다.
   * - initialize, notifications/initialized, ping, tools/list, tools/call 규격을 순수 Map 입출력으로 처리한다.
   */
  @PostMapping("/dev-mcp/mcp")
  public ResponseEntity<Map<String, Object>> handleRpc(@RequestBody Map<String, Object> request) {
    if (request == null) {
      return ResponseEntity.ok(errorResponse(null, ERROR_INVALID_REQUEST, "Invalid Request: body is required"));
    }

    Object id = request.get("id");
    Object methodObj = request.get("method");
    if (!(methodObj instanceof String method) || method.isBlank()) {
      return ResponseEntity.ok(errorResponse(id, ERROR_INVALID_REQUEST, "Invalid Request: method is required"));
    }

    Map<String, Object> params = asMap(request.get("params"));

    try {
      return switch (method) {
        case "initialize" -> ResponseEntity.ok(successResponse(id, handleInitialize(params)));
        case "notifications/initialized" -> ResponseEntity.accepted().build();
        case "ping" -> ResponseEntity.ok(successResponse(id, Map.of()));
        case "tools/list" -> ResponseEntity.ok(successResponse(id, handleToolsList()));
        case "tools/call" -> handleToolsCall(id, params);
        default -> {
          if (method.startsWith("notifications/")) {
            yield ResponseEntity.accepted().build();
          }
          yield ResponseEntity.ok(errorResponse(id, ERROR_METHOD_NOT_FOUND, "Method not found: " + method));
        }
      };
    } catch (Exception e) {
      return ResponseEntity.ok(errorResponse(id, ERROR_INTERNAL_ERROR, "Internal error: " + e.getMessage()));
    }
  }

  /**
   * - 클라이언트가 요청한 protocolVersion 이 지원 목록에 있으면 그대로 맞추고, 없으면 기본 버전을 반환한다.
   * - 서버 정보(serverInfo)와 도구 제공 기능(capabilities.tools)을 함께 응답한다.
   */
  private Map<String, Object> handleInitialize(Map<String, Object> params) {
    String requestedVersion = asString(params.get("protocolVersion"));
    String negotiatedVersion = (requestedVersion != null && SUPPORTED_PROTOCOL_VERSIONS.contains(requestedVersion))
        ? requestedVersion
        : DEFAULT_PROTOCOL_VERSION;

    Map<String, Object> toolsCapability = new LinkedHashMap<>();
    toolsCapability.put("listChanged", false);

    Map<String, Object> capabilities = new LinkedHashMap<>();
    capabilities.put("tools", toolsCapability);

    Map<String, Object> serverInfo = new LinkedHashMap<>();
    serverInfo.put("name", SERVER_NAME);
    serverInfo.put("version", SERVER_VERSION);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("protocolVersion", negotiatedVersion);
    result.put("capabilities", capabilities);
    result.put("serverInfo", serverInfo);
    return result;
  }

  /**
   * - AI 클라이언트가 호출할 수 있는 4개 도구와 각 도구의 JSON Schema 입력 명세를 반환한다.
   */
  private Map<String, Object> handleToolsList() {
    List<Map<String, Object>> tools = List.of(
        toolDefinition(
            "getRecentApiTraces",
            "최근 호출된 API 실행 기록 요약 목록(URI, 상태 코드, 소요 시간, 쿼리 수, N+1 의심 여부)을 조회합니다.",
            schema(
                Map.of(
                    "limit", property("integer", "조회할 최대 기록 개수 (기본값 10)", 10),
                    "onlySuspected", property("boolean", "true 이면 N+1 의심 기록만 필터링 (기본값 false)", false)
                ),
                List.of()
            )
        ),
        toolDefinition(
            "inspectTraceDetail",
            "특정 traceId 의 전체 SQL 실행 순서, 호출한 자바 코드 위치, 트랜잭션 활성 여부, N+1 의심 내역을 상세 조회합니다.",
            schema(
                Map.of(
                    "traceId", property("string", "getRecentApiTraces 에서 확인한 요청 traceId", null)
                ),
                List.of("traceId")
            )
        ),
        toolDefinition(
            "explainPropertyOrigin",
            "Spring Environment 의 PropertySources 를 우선순위대로 추적해 설정값의 최종 출처와 밀려난 후보들을 조회합니다. 민감정보는 자동 마스킹됩니다.",
            schema(
                Map.of(
                    "propertyKey", property("string", "출처를 확인할 Spring 설정 키 (예: spring.datasource.url)", null)
                ),
                List.of("propertyKey")
            )
        ),
        toolDefinition(
            "clearTraces",
            "저장소에 기록된 모든 API 추적 이력을 초기화합니다.",
            schema(Map.of(), List.of())
        )
    );

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("tools", tools);
    return result;
  }

  /**
   * - tools/call 요청의 도구 이름과 인자를 파싱해 DevMcpToolService 메서드를 실행한다.
   * - 도구 실행 중 입력값 오류나 미존재 기록은 MCP content 규격의 isError=true 응답으로 반환한다.
   */
  private ResponseEntity<Map<String, Object>> handleToolsCall(Object id, Map<String, Object> params) {
    String toolName = asString(params.get("name"));
    if (toolName == null || toolName.isBlank()) {
      return ResponseEntity.ok(errorResponse(id, ERROR_INVALID_PARAMS, "Invalid params: tool name is required"));
    }

    Map<String, Object> arguments = asMap(params.get("arguments"));

    try {
      Map<String, Object> toolOutput = switch (toolName) {
        case "getRecentApiTraces" -> toolService.getRecentApiTraces(
            asInt(arguments.get("limit"), 10),
            asBoolean(arguments.get("onlySuspected"), false)
        );
        case "inspectTraceDetail" -> toolService.inspectTraceDetail(
            asString(arguments.get("traceId"))
        );
        case "explainPropertyOrigin" -> toolService.explainPropertyOrigin(
            asString(arguments.get("propertyKey"))
        );
        case "clearTraces" -> toolService.clearTraces();
        default -> null;
      };

      if (toolOutput == null) {
        return ResponseEntity.ok(errorResponse(id, ERROR_INVALID_PARAMS, "Unknown tool: " + toolName));
      }

      return ResponseEntity.ok(successResponse(id, toolCallResult(toJson(toolOutput), false)));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.ok(successResponse(id, toolCallResult(e.getMessage(), true)));
    }
  }

  private Map<String, Object> toolCallResult(String text, boolean isError) {
    Map<String, Object> contentItem = new LinkedHashMap<>();
    contentItem.put("type", "text");
    contentItem.put("text", text);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("content", List.of(contentItem));
    result.put("isError", isError);
    return result;
  }

  private Map<String, Object> toolDefinition(String name, String description, Map<String, Object> inputSchema) {
    Map<String, Object> tool = new LinkedHashMap<>();
    tool.put("name", name);
    tool.put("description", description);
    tool.put("inputSchema", inputSchema);
    return tool;
  }

  private Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("properties", properties);
    if (!required.isEmpty()) {
      schema.put("required", required);
    }
    return schema;
  }

  private Map<String, Object> property(String type, String description, Object defaultValue) {
    Map<String, Object> prop = new LinkedHashMap<>();
    prop.put("type", type);
    prop.put("description", description);
    if (defaultValue != null) {
      prop.put("default", defaultValue);
    }
    return prop;
  }

  private Map<String, Object> successResponse(Object id, Map<String, Object> result) {
    Map<String, Object> response = new LinkedHashMap<>();
    response.put("jsonrpc", JSONRPC_VERSION);
    response.put("id", id);
    response.put("result", result);
    return response;
  }

  private Map<String, Object> errorResponse(Object id, int code, String message) {
    Map<String, Object> error = new LinkedHashMap<>();
    error.put("code", code);
    error.put("message", message);

    Map<String, Object> response = new LinkedHashMap<>();
    response.put("jsonrpc", JSONRPC_VERSION);
    response.put("id", id);
    response.put("error", error);
    return response;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> asMap(Object value) {
    if (value instanceof Map<?, ?> map) {
      return (Map<String, Object>) map;
    }
    return Map.of();
  }

  private String asString(Object value) {
    return value != null ? String.valueOf(value) : null;
  }

  private int asInt(Object value, int defaultValue) {
    if (value instanceof Number number) {
      return number.intValue();
    }
    if (value instanceof String str && !str.isBlank()) {
      try {
        return Integer.parseInt(str.trim());
      } catch (NumberFormatException ignored) {
        return defaultValue;
      }
    }
    return defaultValue;
  }

  private boolean asBoolean(Object value, boolean defaultValue) {
    if (value instanceof Boolean bool) {
      return bool;
    }
    if (value instanceof String str && !str.isBlank()) {
      return Boolean.parseBoolean(str.trim());
    }
    return defaultValue;
  }

  /**
   * - Jackson 직접 의존 없이 Map/List/기본 타입을 MCP text content 용 JSON 문자열로 직렬화한다.
   */
  static String toJson(Object value) {
    StringBuilder sb = new StringBuilder();
    appendJson(sb, value);
    return sb.toString();
  }

  private static void appendJson(StringBuilder sb, Object value) {
    if (value == null) {
      sb.append("null");
    } else if (value instanceof String str) {
      appendJsonString(sb, str);
    } else if (value instanceof Number || value instanceof Boolean) {
      sb.append(value);
    } else if (value instanceof Map<?, ?> map) {
      sb.append('{');
      Iterator<? extends Map.Entry<?, ?>> it = map.entrySet().iterator();
      while (it.hasNext()) {
        Map.Entry<?, ?> entry = it.next();
        appendJsonString(sb, String.valueOf(entry.getKey()));
        sb.append(':');
        appendJson(sb, entry.getValue());
        if (it.hasNext()) {
          sb.append(',');
        }
      }
      sb.append('}');
    } else if (value instanceof Collection<?> collection) {
      sb.append('[');
      Iterator<?> it = collection.iterator();
      while (it.hasNext()) {
        appendJson(sb, it.next());
        if (it.hasNext()) {
          sb.append(',');
        }
      }
      sb.append(']');
    } else {
      appendJsonString(sb, String.valueOf(value));
    }
  }

  private static void appendJsonString(StringBuilder sb, String value) {
    sb.append('"');
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        case '\b' -> sb.append("\\b");
        case '\f' -> sb.append("\\f");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) {
            sb.append(String.format("\\u%04x", (int) c));
          } else {
            sb.append(c);
          }
        }
      }
    }
    sb.append('"');
  }
}
