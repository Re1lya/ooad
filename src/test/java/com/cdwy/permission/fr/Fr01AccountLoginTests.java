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

/** FR-01 账号密码登录 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr01AccountLoginTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-01 NFR-10 登录返回 Bearer JWT；统一会话记在账号的凭证版本上，库中没有会话表")
  protected void FR01_loginReturnsBearerWithoutSessionTable() throws Exception {
    MvcResult response =
        call(
            "POST",
            LOGIN_URL,
            null,
            Map.of("username", "worker", "password", PASSWORD),
            200);
    assertEquals("Bearer", result(response).get("tokenType").asString());
    assertTrue(result(response).get("expiresIn").asLong() > 0);
    assertNull(response.getRequest().getSession(false));
    assertNull(response.getResponse().getHeader("Set-Cookie"));
    // Hibernate may create temporary bulk-mutation tables for @SecondaryTable; these are not
    // persisted business tables.
    Set<String> tables =
        new HashSet<>(
            db.queryForList(
                "select table_name from information_schema.tables where table_schema = database()"
                    + " and table_type = 'BASE TABLE'",
                String.class));
    // 13 张业务表 + 审计日志、授权数据版本 2 张技术表（不进入核心 ER）；JWT 无状态，不存在会话表。
    assertEquals(15, tables.size());
    assertTrue(tables.containsAll(Set.of("sys_rbac_constraint", "sys_rbac_member")));
    assertTrue(tables.stream().anyMatch(t -> t.equalsIgnoreCase("sys_audit_log")));
    assertTrue(tables.stream().anyMatch(t -> t.equalsIgnoreCase("sys_data_version")));
    assertFalse(tables.stream().anyMatch(t -> t.toLowerCase().contains("session")));
    call("GET", ME_URL, employee, null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-01 登录名最长 128 个字符、密码最长 256 个字符：上限内按账号校验返回 401，超出一位返回 400")
  protected void FR01_loginFieldLengthBoundaries() throws Exception {
    loginStatus("u".repeat(128), PASSWORD, 401);
    loginStatus("u".repeat(129), PASSWORD, 400);
    loginStatus("worker", "p".repeat(256), 401);
    loginStatus("worker", "p".repeat(257), 400);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-01 登录名或密码为空、缺少请求体返回 400；账号不存在、已停用返回 401")
  protected void FR01_invalidLoginRequests() throws Exception {
    loginStatus("", PASSWORD, 400);
    loginStatus("worker", "", 400);
    call("POST", LOGIN_URL, null, null, 400);
    loginStatus("nobody", PASSWORD, 401);
    call("PUT", url(USER_STATUS_URL, user), admin, Map.of("enabled", false), 200);
    loginStatus("worker", PASSWORD, 401);
  }

}
