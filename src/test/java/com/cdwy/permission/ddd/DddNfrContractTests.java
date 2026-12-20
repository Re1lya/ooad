package com.cdwy.permission.ddd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.cdwy.permission.NfrContractTests;
import com.cdwy.permission.service.ddd.domain.model.AccessRole;
import com.cdwy.permission.service.ddd.domain.repository.RoleCatalog;
import com.cdwy.permission.service.port.error.ConflictException;
import com.cdwy.permission.support.RequestTransactionBoundary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** NFR 跨功能契约测试的 DDD 路线：复用 NfrContractTests 并补充仓储适配器唯一约束就地翻译测试。 */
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
public class DddNfrContractTests extends NfrContractTests {
  @Autowired
  protected RoleCatalog roleCatalog;

  /** NFR-03：DDD 适配器在保存处就地把唯一约束冲突翻译为 DATA_CONFLICT。 */
  @Test
  @Tag("异常")
  @DisplayName("NFR-03 DDD 仓储适配器把数据库唯一约束冲突就地翻译为 DATA_CONFLICT")
  protected void NFR03_adapterTranslatesUniqueViolation() {
    AccessRole duplicate = new AccessRole();
    duplicate.setCode("teacher");
    duplicate.setName("并发写入的同编码角色");
    ConflictException error = assertThrows(ConflictException.class, () -> roleCatalog.save(duplicate));
    assertEquals("DATA_CONFLICT", error.getCode());
  }
}
