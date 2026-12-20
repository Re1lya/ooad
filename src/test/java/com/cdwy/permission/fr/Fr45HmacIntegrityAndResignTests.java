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

/** FR-45 HMAC 完整性防篡改与重签 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr45HmacIntegrityAndResignTests extends ConsoleTestSupport {
  /** FR-45：重签只处理三张签名表里存在的记录；未登记的表与不存在的 id 都返回 ROW_NOT_FOUND。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-45 重签未登记的表或不存在的记录返回 ROW_NOT_FOUND")
  protected void FR45_resignRejectsUnknownRows() throws Exception {
    expectError(HttpMethod.POST, RESIGN_URL, admin, null, 404, "ROW_NOT_FOUND", "sys_role", role);
    expectError(HttpMethod.POST, RESIGN_URL, admin, null, 404, "ROW_NOT_FOUND", "sys_user", MISSING);
    call(HttpMethod.POST, RESIGN_URL, admin, null, 204, "sys_user", worker);
  }

  /**
   * FR-45：人员记录被直接改库后，在管理员核实重签前不能再写入，单个修改与批量启停都返回 409 INTEGRITY_INVALID。
   * 写入在服务事务提交时才落库，所以本用例不在测试事务里运行，按生产方式真实提交。
   */
  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @Tag("异常")
  @DisplayName("FR-45 篡改的人员记录在重签前修改或批量启停都返回 INTEGRITY_INVALID")
  protected void FR45_tamperedUserRejectsWritesUntilResigned() throws Exception {
    try {
      Map<String, Object> rename = Map.of("displayName", "改名", "personType", "EMPLOYEE");
      db.update("update sys_user set job_title = 'changed' where id = ?", worker);
      expectError(HttpMethod.PUT, USER_URL, admin, rename, 409, "INTEGRITY_INVALID", worker);
      expectError(HttpMethod.PUT, USERS_STATUS_URL, admin, Map.of("enabled", false), 409, "INTEGRITY_INVALID");
      call(HttpMethod.POST, RESIGN_URL, admin, null, 204, "sys_user", worker);
      JsonNode kept = call(HttpMethod.GET, USER_URL, admin, null, 200, worker);
      assertEquals("员工", kept.get("displayName").asString());
      assertTrue(kept.get("enabled").asBoolean());
      assertEquals("改名", call(HttpMethod.PUT, USER_URL, admin, rename, 200, worker).get("displayName").asString());
    } finally {
      TestDatabase.clear(db);
    }
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-45 只允许离线迁移无签名的历史明文数据")
  protected void FR45_explicitLegacyUpgradeRequiresUnsignedPlaintext() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    Protection crypto = context.getBean(Protection.class);
    Runnable upgrade = () -> com.cdwy.permission.infrastructure.integrity.LegacyUpgrade.apply(db, crypto);
    assertThrows(IllegalStateException.class, upgrade::run);
    db.update("update sys_user set signature=null, display_name='旧员工', phone='13800000011'");
    db.update("update sys_user_role set signature=null");
    db.update("update sys_role_permission set signature=null");
    upgrade.run();
    assertTrue(db.queryForObject("select display_name from sys_user where id=?", String.class, user).startsWith("v1:"));
    assertEquals("13800000011", crypto.decrypt(db.queryForObject("select phone from sys_user where id=?", String.class, user)));
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    assertEquals(0, result(call("GET", ALERTS, admin, null, 200)).size());
    assertThrows(IllegalStateException.class, upgrade::run);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @Tag("等价类")
  @DisplayName("FR-45 提交后的签名绑定可正常授权")
  protected void FR45_committedAssignmentsRemainTrusted() throws Exception {
    try {
      grant(url(USER_ROLE_URL, user, role), null);
      grant(url(ROLE_PERMISSION_URL, role, button), null);
      assertEquals(0, result(call("GET", ALERTS, admin, null, 200)).size());
      assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    } finally {
      TestDatabase.clear(db);
    }
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-45 篡改失效并列出异常，只有管理员能逐项重签")
  protected void FR45_liveIntegrityAndControlledRepair() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    for (String table : List.of("sys_user_role", "sys_role_permission", "sys_user")) {
      long id = table.equals("sys_user") ? user : db.queryForObject("select id from " + table + " where role_id=?", Long.class, role);
      if (id == user && table.equals("sys_user")) db.update("update sys_user set job_title='changed' where id=?", id);
      else db.update("update " + table + " set signature='invalid' where id=?", id);
      if (table.equals("sys_user")) call("GET", MY_PERMISSIONS_URL, employee, null, 401);
      else assertEquals(0, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
      assertTrue(result(call("GET", ALERTS, admin, null, 200)).toString().contains(table));
      String repair = ALERTS + "/" + table + "/" + id + "/resign";
      if (!table.equals("sys_user")) call("POST", repair, employee, null, 403);
      call("POST", repair, admin, null, 204);
      assertEquals(1, result(call("GET", MY_PERMISSIONS_URL, employee, null, 200)).size());
    }
  }

}
