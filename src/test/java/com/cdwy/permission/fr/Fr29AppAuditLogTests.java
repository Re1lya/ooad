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

/** FR-29 接入应用审计 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr29AppAuditLogTests extends IdentityTestSupport {
  /** FR-29：审计记录的 before、after 序列化后不能超过列宽。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-29 写入审计记录时 before 内容过长返回 AUDIT_SNAPSHOT_TOO_LARGE")
  protected void FR29_auditSnapshotTooLarge() throws Exception {
    String token =
        call(
                HttpMethod.POST,
                APP_LOGIN_URL,
                null,
                Map.of("username", "SG000001", "password", PASSWORD, "systems", List.of(CPM)),
                200,
                CPM)
            .get("accessToken")
            .asString();
    expectError(
        HttpMethod.POST,
        APP_AUDIT_LOGS_URL,
        token,
        Map.of("type", "UPDATE", "before", Map.of("text", "x".repeat(5000))),
        400,
        "AUDIT_SNAPSHOT_TOO_LARGE",
        CPM);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-29 审计 requestId 64 个字符可以、65 个拒绝；查询每页 100 条可以、101 条拒绝")
  protected void FR29_auditBoundaries() throws Exception {
    Map<String, Object> entry = new HashMap<>(Map.of(
        "type", "ROSTER_CHANGED", "objectType", "class", "objectId", "cpm-class-1", "target", "导入学生名单",
        "before", Map.of("imported", 0), "after", Map.of("imported", 1)));
    entry.put("requestId", "r".repeat(64));
    call("POST", CPM_AUDIT_LOGS_URL, teacher, entry, 201);
    entry.put("requestId", "r".repeat(65));
    call("POST", CPM_AUDIT_LOGS_URL, teacher, entry, 400);
    call("GET", url(CPM_AUDIT_LOGS_PAGE_URL, 1, 100), teacher, null, 200);
    call("GET", url(CPM_AUDIT_LOGS_PAGE_URL, 1, 101), teacher, null, 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-29 审计查询按操作人姓名、操作人编号、起止时间筛选，条件不符时结果为空")
  protected void FR29_auditQueryFilters() throws Exception {
    call("POST", CPM_AUDIT_LOGS_URL, teacher, auditEntry("filter-1", "按条件筛选"), 201);
    OffsetDateTime now = OffsetDateTime.now();
    assertEquals(1, auditTotal("actor", "林"));
    assertEquals(0, auditTotal("actor", "周"));
    assertEquals(1, auditTotal("actorId", String.valueOf(lin)));
    assertEquals(0, auditTotal("actorId", "999999"));
    assertEquals(1, auditTotal("from", now.minusHours(1).toString(), "to", now.plusHours(1).toString()));
    assertEquals(0, auditTotal("from", now.plusHours(1).toString()));
    assertEquals(0, auditTotal("to", now.minusHours(1).toString()));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-29 审计查询的操作人关键字 128 个字符可以、129 个拒绝；对象关键字 255 个字符可以、256 个拒绝")
  protected void FR29_auditFilterLengthBoundaries() throws Exception {
    auditQuery(200, "actor", "林".repeat(128));
    auditQuery(400, "actor", "林".repeat(129));
    auditQuery(200, "target", "按".repeat(255));
    auditQuery(400, "target", "按".repeat(256));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-29 操作人账号删除后，审计记录保留写入时的姓名和角色快照，并标明账号已删除")
  protected void FR29_deletedActorKeepsSnapshot() throws Exception {
    long temp =
        create(USERS_URL, Map.of("username", "SG000500", "displayName", "临时教师", "password", PASSWORD));
    call("PUT", url(USER_ROLE_URL, temp, teacherRole), admin, null, 204);
    String token = appLogin("SG000500", List.of(CPM));
    call("POST", CPM_AUDIT_LOGS_URL, token, auditEntry("deleted-actor", "删除前写入"), 201);
    call("DELETE", url(USER_URL, temp), admin, null, 204);
    JsonNode item = result(call("GET", url(CPM_AUDIT_LOGS_BY_TARGET_URL, "删除前写入"), teacher, null, 200)).get("items").get(0);
    assertEquals("临时教师", item.get("actor").get("name").asString());
    assertEquals(Set.of("teacher"), texts(item.get("actor").get("roles")));
    assertTrue(item.get("actor").get("deleted").asBoolean());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-29 审计关键字里的 % 和 _ 按普通字符匹配；空关键字等于不筛选；不带 before/after 也能写入")
  protected void FR29_auditKeywordsAreLiteral() throws Exception {
    Map<String, Object> plain = new HashMap<>(auditEntry("literal-1", "完成率100%_第一批"));
    plain.remove("before");
    plain.remove("after");
    call("POST", CPM_AUDIT_LOGS_URL, teacher, plain, 201);
    call("POST", CPM_AUDIT_LOGS_URL, teacher, auditEntry("literal-2", "完成率1000第一批"), 201);
    assertEquals(1, auditTotal("target", "100%_"));
    assertEquals(2, auditTotal("target", "完成率", "actor", ""));
    JsonNode item = result(call("GET", url(CPM_AUDIT_LOGS_BY_TARGET_URL, "100%_"), teacher, null, 200)).get("items").get(0);
    assertTrue(item.get("before").isNull());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-29 审计写入按 requestId 幂等，查询按应用隔离并保留操作人快照")
  protected void FR29_auditWriteIsIdempotentAndScoped() throws Exception {
    Map<String, Object> body =
        Map.of(
            "requestId", "req-1",
            "type", "ROSTER_CHANGED",
            "objectType", "class",
            "objectId", "cpm-class-12",
            "target", "导入学生名单",
            "before", Map.of("imported", 0),
            "after", Map.of("imported", 30));
    JsonNode first = result(call("POST", CPM_AUDIT_LOGS_URL, teacher, body, 201));
    JsonNode again = result(call("POST", CPM_AUDIT_LOGS_URL, teacher, body, 201));
    assertEquals(first.get("id").asLong(), again.get("id").asLong());
    assertEquals("林思远", first.get("actor").get("name").asString());
    assertEquals(Set.of("course-admin"), texts(first.get("actor").get("roles")));

    JsonNode page =
        result(call("GET", url(CPM_AUDIT_LOGS_PAGE_URL, 1, 100), teacher, null, 200));
    assertEquals(Set.of("page", "pageSize", "total", "items"), fields(page));
    assertEquals(1, page.get("total").asLong());
    assertEquals(30, page.get("items").get(0).get("after").get("imported").asInt());
    String both = appLogin("SG000001", List.of(CPM, "oa"));
    assertEquals(
        0, result(call("GET", url(APP_AUDIT_LOGS_URL, "oa"), both, null, 200)).get("total").asLong());
    assertEquals(
        1,
        result(call("GET", url(CPM_AUDIT_LOGS_BY_TARGET_URL, "名单"), teacher, null, 200))
            .get("total")
            .asLong());
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-29 应用内没有任何有效权限的用户不能查询审计；请求体校验 400")
  protected void FR29_auditQueryRequiresPermissionInApplication() throws Exception {
    call("GET", CPM_AUDIT_LOGS_URL, outsider, null, 403);
    call("POST", CPM_AUDIT_LOGS_URL, teacher, Map.of("target", "缺少类型"), 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-29 审计管理权限根据实时 RBAC 管理员角色生效，撤销后立即失效")
  protected void FR29_auditAdminAccessFollowsRoleWithoutReissuingToken() throws Exception {
    long consoleAdminRole = db.queryForObject(
        "select id from sys_role where code = 'rbac-admin'", Long.class);
    long user = db.queryForObject(
        "select user_id from sys_account where username = 'SG000191'", Long.class);
    call("GET", CPM_AUDIT_LOGS_URL, outsider, null, 403);
    call("PUT", url(USER_ROLE_URL, user, consoleAdminRole), admin, null, 204);
    call("GET", CPM_AUDIT_LOGS_URL, outsider, null, 200);
    call("DELETE", url(USER_ROLE_URL, user, consoleAdminRole), admin, null, 204);
    call("GET", CPM_AUDIT_LOGS_URL, outsider, null, 403);
  }

}
