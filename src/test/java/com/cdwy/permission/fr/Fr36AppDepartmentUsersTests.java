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

/** FR-36 部门人员查询 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr36AppDepartmentUsersTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-36 部门人员分页：每页 1 与 100 条可以，0 与 101 条拒绝；关键字 100 个字符可以、101 个拒绝")
  protected void FR36_departmentUserPagingBoundaries() throws Exception {
    long engineering = 0;
    for (JsonNode d : result(call("GET", url(CPM_SUBDEPARTMENTS_URL, hq), teacher, null, 200)).get("items"))
      if (d.get("name").asString().equals("工程管理部")) engineering = d.get("id").asLong();
    create(USERS_URL, Map.of("username", "SG000002", "displayName", "陈嘉禾", "password", PASSWORD, "departmentId", engineering));
    JsonNode one = result(call("GET", url(CPM_DEPARTMENT_USERS_PAGED_URL, engineering, 1, 1), teacher, null, 200));
    assertEquals(1, one.get("items").size());
    assertEquals(2, one.get("total").asLong());
    call("GET", url(CPM_DEPARTMENT_USERS_PAGED_URL, engineering, 1, 100), teacher, null, 200);
    call("GET", url(CPM_DEPARTMENT_USERS_PAGED_URL, engineering, 1, 0), teacher, null, 400);
    call("GET", url(CPM_DEPARTMENT_USERS_PAGED_URL, engineering, 1, 101), teacher, null, 400);
    call("GET", url(CPM_DEPARTMENT_USERS_SEARCH_URL, engineering, "很".repeat(100)), teacher, null, 200);
    call("GET", url(CPM_DEPARTMENT_USERS_SEARCH_URL, engineering, "很".repeat(101)), teacher, null, 400);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-36 按工号筛选部门成员且仅返回目录字段")
  protected void FR36_departmentUsers() throws Exception {
    long roadOffice =
        result(call("GET", url(CPM_SUBDEPARTMENTS_URL, rd), teacher, null, 200))
            .get("items")
            .get(0)
            .get("id")
            .asLong();
    JsonNode page =
        result(call("GET", url(CPM_DEPARTMENT_USERS_URL, roadOffice), teacher, null, 200));
    assertEquals(Set.of("page", "pageSize", "total", "items"), fields(page));
    assertEquals(1, page.get("total").asLong());
    JsonNode user = page.get("items").get(0);
    assertEquals(Set.of("userId", "no", "name", "departmentId", "departmentName"), fields(user));
    assertEquals("SG000191", user.get("userId").asString());
    assertEquals("SG000191", user.get("no").asString());
    assertEquals("周雨桐", user.get("name").asString());
    assertEquals(roadOffice, user.get("departmentId").asLong());
    assertEquals("综合办公室", user.get("departmentName").asString());
    assertEquals(
        1,
        result(
                call(
                    "GET",
                    url(CPM_DEPARTMENT_USERS_SEARCH_URL, roadOffice, "0191"),
                    teacher,
                    null,
                    200))
            .get("total")
            .asLong());
    assertEquals(
        0,
        result(
                call(
                    "GET",
                    url(CPM_DEPARTMENT_USERS_SEARCH_URL, roadOffice, "SG0000"),
                    teacher,
                    null,
                    200))
            .get("total")
            .asLong());
    JsonNode missing =
        result(call("GET", url(CPM_DEPARTMENT_USERS_URL, 999999), teacher, null, 404));
    assertEquals("IDENTITY_DEPARTMENT_NOT_FOUND", missing.get("code").asString());
    call("GET", url(CPM_DEPARTMENT_USERS_URL, roadOffice), outsider, null, 403);
  }

  /** 拒绝未知部门及无授权的目录访问。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-36 拒绝未知部门及无授权的目录访问")
  protected void FR36_departmentDirectoryRejectsMissingAndUnauthorized() throws Exception {
    JsonNode missing = result(call("GET", url(CPM_DEPARTMENT_USERS_URL, 999999), teacher, null, 404));
    assertEquals("IDENTITY_DEPARTMENT_NOT_FOUND", missing.get("code").asString());
    call("GET", url(CPM_DEPARTMENT_USERS_URL, rd), outsider, null, 403);
  }

}
