package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.config.*;
import com.cdwy.permission.controller.common.ApiExceptionHandler;
import com.cdwy.permission.entity.role.Role;
import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.service.auth.ConsoleCatalog;
import com.cdwy.permission.service.port.data.DirectoryData;
import com.cdwy.permission.support.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import tools.jackson.databind.JsonNode;

/** FR-30 继承变更审计 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr30HierarchyAuditTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @Tag("异常")
  @DisplayName("FR-30 重复建立已有的继承不再写审计；被拒绝的成环继承也不写审计")
  protected void FR30_noAuditForIdempotentOrRejectedChanges() throws Exception {
    long before = result(call("GET", url(AUDIT_LOGS_OF_SYSTEM_URL, "rbac"), admin, null, 200)).get("total").asLong();
    call("PUT", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    call("PUT", url(ROLE_INHERIT_URL, teacherRole, adminRole), admin, null, 400);
    assertEquals(before, result(call("GET", url(AUDIT_LOGS_OF_SYSTEM_URL, "rbac"), admin, null, 200)).get("total").asLong());
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-30 两个 128 字名称的角色建立继承时，审计对象描述按 255 字截断并以“…”结尾")
  protected void FR30_longRoleNamesAreTruncatedInAudit() throws Exception {
    long senior = create(ROLES_URL, Map.of("code", "long-senior", "name", "甲".repeat(128)));
    long junior = create(ROLES_URL, Map.of("code", "long-junior", "name", "乙".repeat(128)));
    call("PUT", url(ROLE_INHERIT_URL, senior, junior), admin, null, 204);
    String target = result(call("GET", url(AUDIT_LOGS_OF_SYSTEM_URL, "rbac"), admin, null, 200)).get("items").get(0).get("target").asString();
    assertEquals(255, target.length());
    assertTrue(target.startsWith("甲") && target.endsWith("…"));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-30 角色继承建立与解除写入审计记录，操作人为当前管理员")
  protected void FR30_hierarchyChangesAreAudited() throws Exception {
    call("DELETE", url(ROLE_INHERIT_URL, adminRole, teacherRole), admin, null, 204);
    JsonNode page = result(call("GET", url(AUDIT_LOGS_OF_SYSTEM_URL, "rbac"), admin, null, 200));
    assertEquals(2, page.get("total").asLong());
    JsonNode latest = page.get("items").get(0);
    assertEquals("ROLE_INHERITANCE_REMOVED", latest.get("type").asString());
    assertEquals("rbac-role-" + adminRole, latest.get("objectId").asString());
    assertEquals("系统管理员", latest.get("actor").get("name").asString());
    assertEquals("ROLE_INHERITANCE_ADDED", page.get("items").get(1).get("type").asString());
    call("GET", AUDIT_LOGS_URL, login("SG000001", PASSWORD), null, 403);
  }

}
