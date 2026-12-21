package com.cdwy.permission.fr;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;

/** FR-23 RBAC1 核心双实现 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr23Rbac1DualStrategyTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-23 不配置设计路线时按默认的 structured 装配，配置 ddd 时为 ddd；系统信息报告实际装载的路线和授权模型 RBAC2，没有任何授权的普通用户也能在工作台看到")
  protected void FR23_defaultStrategyIsStructured() throws Exception {
    JsonNode info = result(call("GET", "/api/system-info", employee, null, 200));
    assertEquals(strategy(), info.get("backendStrategy").asString());
    assertEquals(strategy(), info.get("modules").get("hierarchy").asString());
    assertEquals(strategy(), info.get("modules").get("duties").asString());
    assertEquals("RBAC2", info.get("authorizationModel").asString());
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-23 没有令牌不能查看实际装载的路线")
  protected void FR23_strategyNeedsLogin() throws Exception {
    call("GET", "/api/system-info", null, null, 401);
  }

}
