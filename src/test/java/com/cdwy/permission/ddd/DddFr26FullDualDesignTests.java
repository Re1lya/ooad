package com.cdwy.permission.ddd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cdwy.permission.fr.Fr26FullDualDesignTests;
import com.cdwy.permission.service.ddd.domain.model.DepartmentNode;
import com.cdwy.permission.service.ddd.domain.model.ProtectedResource;
import com.cdwy.permission.service.port.error.InvalidDataException;
import com.cdwy.permission.support.RequestTransactionBoundary;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** FR-26 全业务双设计 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=first-review-integration-signing-secret-32-bytes",
      "permission.policy.external-max-days=7",
      "permission.policy.temporary-max-days=3",
      "permission.cors.allowed-origins=http://course.example, http://127.0.0.1:5173",
      "app.backend-strategy=ddd"
    })
public class DddFr26FullDualDesignTests extends Fr26FullDualDesignTests {
  private static final String SYSTEM_INFO_URL = "/api/system-info";

  /** 防止仅切换角色图，却把整个系统误报为面向对象模式。 */
  @Test
  @DisplayName("FR-26 DDD 模式下每个业务模块都报告 ddd 实现")
 @Tag("等价类")
  protected void FR26_reportsEverySelectedBusinessImplementation() throws Exception {
    for (String module : java.util.List.of("users", "departments", "systems", "roles",
        "permissions", "resources", "authorization", "hierarchy", "authentication", "directorySync",
        "duties")) {
      mvc.perform(get(SYSTEM_INFO_URL).header("Authorization", "Bearer " + admin))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.modules." + module).value("ddd"));
    }
  }

  /**
   * FR-26：领域对象自行守住格式不变量。HTTP 请求在 API 层已按同样规则校验（返回 BAD_REQUEST），这些错误码只在领域对象被绕过
   * API 层直接使用时出现。
   */
  @Test
  @Tag("异常")
  @DisplayName("FR-26 领域对象拒绝不合法的资源路径、权限码、operationId 与部门编码")
  protected void FR26_domainObjectsGuardFormats() {
    ProtectedResource resource = new ProtectedResource();
    resource.setPath("/api/**");
    assertEquals("API_RESOURCE_PATH_INVALID", code(resource::assertPath));
    resource.setCode("1bad");
    assertEquals("API_RESOURCE_CODE_INVALID", code(resource::assertCode));
    resource.setOperationId("bad id");
    assertEquals("API_OPERATION_ID_INVALID", code(resource::assertOperationId));
    DepartmentNode department = new DepartmentNode();
    assertEquals(
        "DEPARTMENT_CODE_INVALID",
        code(() -> department.assertUnique("-bad", List.of(), null, "部门")));
  }

  private static String code(Executable action) {
    return assertThrows(InvalidDataException.class, action).getCode();
  }
}
