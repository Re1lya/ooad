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

/** FR-08 前端权限树 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr08PermissionTreeTests extends ConsoleTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-08 菜单树拒绝环路、跨应用上级和以按钮为上级")
  protected void FR08_menuTreeRejectsCyclesCrossApplicationParentsAndButtonParents() throws Exception {
    call(
        "PUT",
        url(PERMISSION_URL, menu),
        admin,
        Map.of("name", "课程", "type", "MENU", "parentId", menu),
        400);
    call(
        "PUT",
        url(PERMISSION_URL, menu),
        admin,
        Map.of("name", "课程", "type", "BUTTON", "parentId", button),
        400);
    long other = create(SYSTEMS_URL, Map.of("code", "other", "name", "其他"));
    call(
        "POST",
        PERMISSIONS_URL,
        admin,
        Map.of(
            "systemId",
            other,
            "code",
            "other:button",
            "name",
            "按钮",
            "type",
            "BUTTON",
            "parentId",
            menu),
        400);
    call(
        "POST",
        PERMISSIONS_URL,
        admin,
        Map.of("systemId", system, "code", "bad:button", "name", "按钮", "type", "BUTTON"),
        400);
    call(
        "POST",
        PERMISSIONS_URL,
        admin,
        Map.of("systemId", system, "code", "bad:api", "name", "API", "type", "API"),
        400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-08 同一应用的菜单下挂按钮与子菜单，权限树按层级返回")
  protected void FR08_menuTreeIsReturnedByLevel() throws Exception {
    long sub =
        create(
            PERMISSIONS_URL,
            Map.of(
                "systemId", system, "code", "course:sub", "name", "子菜单", "type", "MENU",
                "parentId", menu, "menuPath", "/courses/sub"));
    JsonNode tree = result(call("GET", url(PERMISSION_TREE_URL, system), admin, null, 200));
    assertEquals(1, tree.size());
    JsonNode root = tree.get(0);
    assertEquals(menu, root.get("permission").get("id").asLong());
    Set<Long> children = new HashSet<>();
    root.get("children").forEach(c -> children.add(c.get("permission").get("id").asLong()));
    assertEquals(Set.of(button, sub), children);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-08 权限码与名称 128 个字符可以、129 个拒绝；菜单地址 255 个字符可以、256 个拒绝")
  protected void FR08_permissionFieldBoundaries() throws Exception {
    createMenu("m".repeat(128), "名", "/a", 201);
    createMenu("n".repeat(129), "名", "/a", 400);
    createMenu("max-name", "名".repeat(128), "/a", 201);
    createMenu("over-name", "名".repeat(129), "/a", 400);
    createMenu("max-path", "地址上限", "/" + "p".repeat(254), 201);
    createMenu("over-path", "地址超长", "/" + "p".repeat(255), 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-08 不指定应用时列出全部应用的菜单和按钮，权限树同样包含各应用的根菜单；删除没有引用的按钮")
  protected void FR08_listAllApplicationsAndDeleteUnusedButton() throws Exception {
    Set<String> all = codes(call("GET", PERMISSIONS_URL, admin, null, 200));
    assertTrue(all.containsAll(Set.of("course:menu", "course:list", "rbac.users")));
    Set<String> roots = new HashSet<>();
    result(call("GET", "/api/permissions/tree", admin, null, 200)).forEach(n -> roots.add(n.get("permission").get("code").asString()));
    assertTrue(roots.containsAll(Set.of("course:menu", "rbac.users")));
    long spare =
        create(PERMISSIONS_URL, Map.of("systemId", system, "code", "course:spare", "name", "备用", "type", "BUTTON", "parentId", menu));
    call("DELETE", url(PERMISSION_URL, spare), admin, null, 204);
    assertFalse(codes(call("GET", PERMISSIONS_URL, admin, null, 200)).contains("course:spare"));
  }

  /** FR-08：前端权限树的结构规则。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-08 前端权限：编码重复、按钮无上级、按钮带地址、上级不合法、形成环路、有子节点改按钮、仍被使用")
  protected void FR08_permissionTreeCodes() throws Exception {
    expectError(
        HttpMethod.POST, PERMISSIONS_URL, admin, menuBody("course:menu", "/duplicate", null), 409, "PERMISSION_CODE_EXISTS");
    expectError(
        HttpMethod.POST, PERMISSIONS_URL, admin, buttonBody("orphan", null), 400, "BUTTON_PARENT_REQUIRED");
    Map<String, Object> pathy = buttonBody("pathy", menu);
    pathy.put("menuPath", "/pathy");
    expectError(HttpMethod.POST, PERMISSIONS_URL, admin, pathy, 400, "BUTTON_PATH_NOT_ALLOWED");
    long extraButton = create(PERMISSIONS_URL, buttonBody("course:extra", menu));
    expectError(
        HttpMethod.POST,
        PERMISSIONS_URL,
        admin,
        buttonBody("under-button", extraButton),
        400,
        "PERMISSION_PARENT_INVALID");
    long child = create(PERMISSIONS_URL, menuBody("course:sub", "/courses/sub", menu));
    expectError(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "课程", "type", "MENU", "menuPath", "/courses", "parentId", child),
        400,
        "PERMISSION_CYCLE",
        menu);
    long other = create(PERMISSIONS_URL, menuBody("other", "/other", null));
    expectError(
        HttpMethod.PUT,
        PERMISSION_URL,
        admin,
        Map.of("name", "课程", "type", "BUTTON", "parentId", other),
        409,
        "PERMISSION_HAS_CHILDREN",
        menu);
    expectError(HttpMethod.DELETE, PERMISSION_URL, admin, null, 409, "PERMISSION_IN_USE", menu);
  }

}
