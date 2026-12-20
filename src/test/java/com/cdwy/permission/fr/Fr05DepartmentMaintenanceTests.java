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

/** FR-05 部门维护 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr05DepartmentMaintenanceTests extends ConsoleTestSupport {
  @Test
  @Tag("异常")
  @DisplayName("FR-05 部门树防环，有子部门或员工时不能删除")
  protected void FR05_departmentTreeAndDeleteReferencesRemainConsistent() throws Exception {
    long root = create(DEPARTMENTS_URL, Map.of("name", "信息部"));
    long child = create(DEPARTMENTS_URL, Map.of("name", "开发组", "parentId", root));
    call("PUT", url(DEPARTMENT_URL, root), admin, Map.of("name", "信息部", "parentId", child), 400);
    call("DELETE", url(DEPARTMENT_URL, root), admin, null, 409);
    call(
        "PUT",
        url(USER_URL, user),
        admin,
        Map.of("displayName", "员工", "departmentId", child, "personType", "EMPLOYEE"),
        200);
    call("DELETE", url(DEPARTMENT_URL, child), admin, null, 409);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-05 新建上级与下级部门、改名、调整上级、删除没有下级和人员的部门都成功")
  protected void FR05_departmentLifecycle() throws Exception {
    long head = create(DEPARTMENTS_URL, Map.of("name", "总公司"));
    long branch = create(DEPARTMENTS_URL, Map.of("name", "分公司"));
    long office = create(DEPARTMENTS_URL, Map.of("name", "办公室", "parentId", head));
    call("PUT", url(DEPARTMENT_URL, office), admin, Map.of("name", "综合办公室", "parentId", branch), 200);
    JsonNode moved = find(result(call("GET", DEPARTMENTS_URL, admin, null, 200)), office);
    assertEquals("综合办公室", moved.get("name").asString());
    assertEquals(branch, moved.get("parentId").asLong());
    call("DELETE", url(DEPARTMENT_URL, office), admin, null, 204);
    assertNull(find(result(call("GET", DEPARTMENTS_URL, admin, null, 200)), office));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-05 部门名称 128 个字符可以、129 个拒绝；编码 64 位可以、65 位拒绝；只剩一个下级时仍不能删除，删掉下级后可以删除")
  protected void FR05_departmentBoundaries() throws Exception {
    create(DEPARTMENTS_URL, Map.of("name", "部".repeat(128)));
    call("POST", DEPARTMENTS_URL, admin, Map.of("name", "部".repeat(129)), 400);
    create(DEPARTMENTS_URL, Map.of("name", "编码上限", "code", "D".repeat(64)));
    call("POST", DEPARTMENTS_URL, admin, Map.of("name", "编码超长", "code", "D".repeat(65)), 400);
    long parent = create(DEPARTMENTS_URL, Map.of("name", "上级"));
    long child = create(DEPARTMENTS_URL, Map.of("name", "唯一下级", "parentId", parent));
    call("DELETE", url(DEPARTMENT_URL, parent), admin, null, 409);
    call("DELETE", url(DEPARTMENT_URL, child), admin, null, 204);
    call("DELETE", url(DEPARTMENT_URL, parent), admin, null, 204);
  }

  /** FR-05：部门同级不重名、编码唯一、树不成环，有子部门或员工时不能删除。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-05 部门：同级重名、编码重复、形成环路、仍被使用时分别返回对应错误码")
  protected void FR05_departmentCodes() throws Exception {
    long root = create(DEPARTMENTS_URL, Map.of("name", "总公司", "code", "HQ"));
    long child = create(DEPARTMENTS_URL, Map.of("name", "财务部", "parentId", root));
    expectError(HttpMethod.POST, DEPARTMENTS_URL, admin, Map.of("name", "总公司"), 409, "DEPARTMENT_NAME_EXISTS");
    expectError(
        HttpMethod.POST, DEPARTMENTS_URL, admin, Map.of("name", "分公司", "code", "HQ"), 409, "DEPARTMENT_CODE_EXISTS");
    expectError(
        HttpMethod.PUT,
        DEPARTMENT_URL,
        admin,
        Map.of("name", "总公司", "code", "HQ", "parentId", child),
        400,
        "DEPARTMENT_CYCLE",
        root);
    expectError(HttpMethod.DELETE, DEPARTMENT_URL, admin, null, 409, "DEPARTMENT_IN_USE", root);
  }

}
