package com.cdwy.permission.ddd;

import com.cdwy.permission.fr.Fr33AppFrontendPermissionCheckTests;
import com.cdwy.permission.support.RequestTransactionBoundary;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** FR-33 前端权限码校验 的 DDD 路线验收测试：复用对应结构化用例并在 ddd 模式下重跑。 */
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
public class DddFr33AppFrontendPermissionCheckTests extends Fr33AppFrontendPermissionCheckTests {
  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }
}
