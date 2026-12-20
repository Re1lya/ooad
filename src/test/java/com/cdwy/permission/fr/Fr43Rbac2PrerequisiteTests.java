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

/** FR-43 RBAC2 先决约束 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr43Rbac2PrerequisiteTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-43 间接获得一个先决角色或权限即可授予目标")
  protected void FR43_inheritedPrerequisites() throws Exception {
    long a = role("a"), b = role("b");
    rule("REQUIRES", "ROLE", a, b);
    rule("REQUIRES", "PERMISSION", menu, button);
    grant(url(USER_ROLE_URL, user, b), "RBAC_PREREQUISITE_MISSING");
    grant(url(ROLE_PERMISSION_URL, role, button), "RBAC_PREREQUISITE_MISSING");
    edge(role, a, "PUT", 204);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, b), null);
    grant(url(ROLE_PERMISSION_URL, a, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-43 系统停用会移除跨系统先决条件时必须拒绝")
  protected void FR43_disablingSystemMustPreserveCrossSystemPrerequisite() throws Exception {
    long other = create(SYSTEMS_URL, Map.of("code", "office", "name", "办公系统"));
    long target = create(PERMISSIONS_URL, Map.of("systemId", other, "code", "office:menu",
        "name", "办公", "type", "MENU", "menuPath", "/office"));
    rule("REQUIRES", "PERMISSION", menu, target);
    grant(url(ROLE_PERMISSION_URL, role, menu), null);
    grant(url(ROLE_PERMISSION_URL, role, target), null);
    MvcResult denied = call("PUT", SYSTEMS_URL + "/" + system + "/status", admin,
        Map.of("enabled", false), 409);
    assertTrue(result(denied).toString().contains("RBAC_PREREQUISITE_MISSING"));
    assertTrue(db.queryForObject("select enabled from biz_system where id=?", Boolean.class, system));
  }

  /** 先授予先决角色后直接授予目标角色。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-43 先授予先决角色后直接授予目标角色")
  protected void FR43_directPrerequisiteAllowsRole() throws Exception {
    long next = role("next");
    rule("REQUIRES", "ROLE", role, next);
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(USER_ROLE_URL, user, next), null);
    assertEquals(2, result(call("GET", USERS_URL + "/" + user + "/roles", admin, null, 200)).size());
  }

}
