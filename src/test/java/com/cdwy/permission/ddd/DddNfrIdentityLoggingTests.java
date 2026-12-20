package com.cdwy.permission.ddd;

import com.cdwy.permission.NfrIdentityLoggingTests;
import com.cdwy.permission.support.RequestTransactionBoundary;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** NFR-11 接入应用分层日志测试的 DDD 路线。 */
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
public class DddNfrIdentityLoggingTests extends NfrIdentityLoggingTests {
  /** DDD 路线的应用服务日志层名。 */
  @Override
  protected String layer() {
    return "DDD-Application";
  }
}
