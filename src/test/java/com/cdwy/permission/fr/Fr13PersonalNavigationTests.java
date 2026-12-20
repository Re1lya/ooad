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

/** FR-13 个人导航 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr13PersonalNavigationTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-13 个人菜单保留祖先容器，祖先不因此获得接口权限")
  protected void FR13_menuTreeKeepsAncestorsAsContainersWithoutGrantingTheirApi() throws Exception {
    grant();
    JsonNode tree = result(call("GET", MY_MENU_URL, employee, null, 200));
    assertEquals(menu, tree.get(0).get("permission").get("id").asLong());
    assertFalse(tree.get(0).get("granted").asBoolean());
    assertTrue(tree.get(0).get("children").get(0).get("granted").asBoolean());
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-13 没有任何授权时导航为空；只授权第三层按钮时，两层祖先菜单都作为不授权的容器出现")
  protected void FR13_navigationDepthBoundaries() throws Exception {
    assertEquals(0, result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "course"), employee, null, 200)).size());
    long sub =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId", system, "code", "course:sub", "name", "子菜单", "type", "MENU",
                "parentId", menu, "menuPath", "/courses/sub"));
    long leaf =
        create(
            PERMISSIONS_URL,
            Map.of("systemId", system, "code", "course:leaf", "name", "叶子按钮", "type", "BUTTON", "parentId", sub));
    call("PUT", url(ROLE_PERMISSION_URL, role, leaf), admin, null, 204);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    JsonNode tree = result(call("GET", url(MY_MENU_OF_SYSTEM_URL, "course"), employee, null, 200));
    JsonNode top = tree.get(0);
    assertEquals(menu, top.get("permission").get("id").asLong());
    assertFalse(top.get("granted").asBoolean());
    JsonNode middle = top.get("children").get(0);
    assertEquals(sub, middle.get("permission").get("id").asLong());
    assertFalse(middle.get("granted").asBoolean());
    assertTrue(middle.get("children").get(0).get("granted").asBoolean());
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-13 没有令牌或账号停用后不能读取个人导航")
  protected void FR13_navigationRequiresValidIdentity() throws Exception {
    call("GET", url(MY_MENU_OF_SYSTEM_URL, "course"), null, null, 401);
    call("PUT", url(USER_STATUS_URL, user), admin, Map.of("enabled", false), 200);
    call("GET", url(MY_MENU_OF_SYSTEM_URL, "course"), employee, null, 401);
  }

}
