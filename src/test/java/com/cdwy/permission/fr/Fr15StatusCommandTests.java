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

/** FR-15 状态独立变更 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr15StatusCommandTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-15 状态接口停用后影响全部持有者，且不改动普通字段")
  protected void FR15_statusCommandsAffectAllHoldersWithoutChangingOrdinaryFields() throws Exception {
    grant();
    demo(200);
    for (String route :
        List.of(
            url(PERMISSION_URL, button),
            url(PERMISSION_URL, menu),
            url(RESOURCE_URL, resource))) {
      call("PUT", route + "/status", admin, Map.of("active", false), 200);
      demo(403);
      call("PUT", route + "/status", admin, Map.of("active", true), 200);
      demo(200);
    }
    for (String route : List.of(url(ROLE_URL, role), url(SYSTEM_URL, system))) {
      call("PUT", route + "/status", admin, Map.of("enabled", false), 200);
      demo(403);
      call("PUT", route + "/status", admin, Map.of("enabled", true), 200);
      demo(200);
    }
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-15 普通编辑不能夹带状态字段，改名不影响已有授权")
  protected void FR15_ordinaryEditsCannotSmuggleStatusAndNamesDoNotRevokeGrants() throws Exception {
    grant();
    call(
        "PUT",
        url(PERMISSION_URL, button),
        admin,
        Map.of("name", "查看课程", "type", "BUTTON", "parentId", menu, "active", false),
        400);
    call("PUT", url(ROLE_URL, role), admin, Map.of("name", "教师", "enabled", false), 400);
    call("PUT", url(SYSTEM_URL, system), admin, Map.of("name", "课程", "enabled", false), 400);
    call(
        "PUT",
        url(USER_URL, user),
        admin,
        Map.of("displayName", "员工", "personType", "EMPLOYEE", "enabled", false),
        400);
    call(
        "PUT",
        url(PERMISSION_URL, button),
        admin,
        Map.of("name", "查看课程列表", "type", "BUTTON", "parentId", menu),
        200);
    demo(200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-15 把状态设成当前值是幂等的：重复启用、重复停用都返回 200，名称等普通字段不变")
  protected void FR15_settingCurrentStatusIsIdempotent() throws Exception {
    JsonNode enabled = result(call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", true), 200));
    assertTrue(enabled.get("enabled").asBoolean());
    call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", false), 200);
    JsonNode again = result(call("PUT", url(ROLE_STATUS_URL, role), admin, Map.of("enabled", false), 200));
    assertFalse(again.get("enabled").asBoolean());
    assertEquals("教师", again.get("name").asString());
  }

  /** 批量启停重复提交同一目标状态时幂等，变更计数归零且不改动人员姓名等普通字段。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-15 批量启停人员重复提交同一状态时变更数为 0，普通资料字段不变")
  protected void FR15_bulkUserStatusIsIdempotentAndPreservesProfileFields() throws Exception {
    JsonNode firstDisable =
        result(call("PUT", USERS_STATUS_URL, admin, Map.of("enabled", false), 200));
    assertEquals(1, firstDisable.get("changed").asInt());
    JsonNode secondDisable =
        result(call("PUT", USERS_STATUS_URL, admin, Map.of("enabled", false), 200));
    assertEquals(0, secondDisable.get("changed").asInt());
    JsonNode workerNode = result(call("GET", url(USER_URL, user), admin, null, 200));
    assertFalse(workerNode.get("enabled").asBoolean());
    assertEquals("员工", workerNode.get("displayName").asString());

    JsonNode firstEnable =
        result(call("PUT", USERS_STATUS_URL, admin, Map.of("enabled", true), 200));
    assertEquals(1, firstEnable.get("changed").asInt());
    JsonNode secondEnable =
        result(call("PUT", USERS_STATUS_URL, admin, Map.of("enabled", true), 200));
    assertEquals(0, secondEnable.get("changed").asInt());
  }

}
