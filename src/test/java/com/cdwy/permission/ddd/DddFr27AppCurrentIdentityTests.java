package com.cdwy.permission.ddd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cdwy.permission.fr.Fr27AppCurrentIdentityTests;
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

/** FR-27 接入应用身份查询 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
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
public class DddFr27AppCurrentIdentityTests extends Fr27AppCurrentIdentityTests {
  private static final String SYSTEM_INFO_URL = "/api/system-info";

  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }

  /** 接入应用身份模块报告实际装载的 DDD 实现。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-27 DDD 模式下统一身份模块报告 ddd 实现")
  protected void FR27_identityModuleReportsDdd() throws Exception {
    mvc.perform(get(SYSTEM_INFO_URL).header("Authorization", "Bearer " + admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.modules.identity").value("ddd"));
  }
}
