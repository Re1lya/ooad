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

/** FR-35 部门目录查询 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr35AppDepartmentDirectoryTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-35 部门分页：每页 1 条只返回一条且总数不变，超过最后一页返回空列表；关键字 100 个字符可以")
  protected void FR35_departmentPagingBoundaries() throws Exception {
    JsonNode first = result(call("GET", url(CPM_ROOTS_PAGED_URL, 1, 1), teacher, null, 200));
    assertEquals(1, first.get("items").size());
    assertEquals(2, first.get("total").asLong());
    JsonNode beyond = result(call("GET", url(CPM_ROOTS_PAGED_URL, 3, 1), teacher, null, 200));
    assertEquals(0, beyond.get("items").size());
    assertEquals(2, beyond.get("total").asLong());
    call("GET", url(CPM_ROOTS_PAGED_URL, 1, 100), teacher, null, 200);
    call("GET", url(CPM_DEPARTMENTS_SEARCH_URL, "很".repeat(100)), teacher, null, 200);
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-35 逐层查询部门：不传 parentId 为根部门，传入为直接子部门；字段与分页结构符合契约")
  protected void FR35_departmentsAreListedLevelByLevel() throws Exception {
    JsonNode roots = result(call("GET", CPM_DEPARTMENTS_URL, teacher, null, 200));
    assertEquals(Set.of("page", "pageSize", "total", "items"), fields(roots));
    assertEquals(1, roots.get("page").asInt());
    assertEquals(20, roots.get("pageSize").asInt());
    assertEquals(2, roots.get("total").asLong());
    JsonNode first = roots.get("items").get(0);
    assertEquals(Set.of("id", "code", "name", "parentId", "hasChildren"), fields(first));
    assertEquals("HQ", first.get("code").asString());
    assertTrue(first.get("parentId").isNull());
    assertTrue(first.get("hasChildren").asBoolean());

    JsonNode children =
        result(call("GET", url(CPM_SUBDEPARTMENTS_URL, hq), teacher, null, 200));
    assertEquals(List.of("HQ-ENG", "HQ-OFF"), codes(children));
    assertEquals(hq, children.get("items").get(0).get("parentId").asLong());
    assertFalse(children.get("items").get(0).get("hasChildren").asBoolean());

    JsonNode paged =
        result(
            call(
                "GET", url(CPM_SUBDEPARTMENTS_PAGE_URL, hq, 2, 1), teacher, null, 200));
    assertEquals(2, paged.get("total").asLong());
    assertEquals(List.of("HQ-OFF"), codes(paged));
    assertEquals(
        List.of("RD"),
        codes(result(call("GET", url(CPM_DEPARTMENTS_SEARCH_URL, "道路"), teacher, null, 200))));
    assertEquals(
        List.of("HQ-ENG"),
        codes(
            result(
                call("GET", url(CPM_SUBDEPARTMENTS_SEARCH_URL, hq, "eng"), teacher, null, 200))));
    assertEquals(
        List.of(),
        codes(result(call("GET", url(CPM_DEPARTMENTS_SEARCH_URL, "100%25"), teacher, null, 200))),
        "通配符按字面匹配");
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-35 部门查询参数校验：页码、每页条数、关键字长度 400；上级部门不存在 404；没有授权 403")
  protected void FR35_departmentQueryValidationAndAccess() throws Exception {
    call("GET", url(CPM_DEPARTMENTS_PAGE_URL, 0), teacher, null, 400);
    call("GET", url(CPM_DEPARTMENTS_SIZE_URL, 0), teacher, null, 400);
    call("GET", url(CPM_DEPARTMENTS_SIZE_URL, 101), teacher, null, 400);
    call("GET", url(CPM_SUBDEPARTMENTS_URL, 0), teacher, null, 400);
    call("GET", url(CPM_DEPARTMENTS_SEARCH_URL, "很".repeat(101)), teacher, null, 400);
    JsonNode missing =
        result(call("GET", url(CPM_SUBDEPARTMENTS_URL, 999999), teacher, null, 404));
    assertEquals("IDENTITY_DEPARTMENT_NOT_FOUND", missing.get("code").asString());
    JsonNode forbidden = result(call("GET", CPM_DEPARTMENTS_URL, outsider, null, 403));
    assertEquals("FORBIDDEN", forbidden.get("code").asString());
  }

  @Test
  @Tag("等价类")
  @Tag("异常")
  @DisplayName("FR-35 部门名称同一上级下唯一、编码全局唯一；未填编码时自动编码")
  protected void FR35_departmentNamesAreUniquePerParentAndCodesAreUnique() throws Exception {
    call("POST", DEPARTMENTS_URL, admin, Map.of("name", "综合办公室", "parentId", hq), 409);
    call("POST", DEPARTMENTS_URL, admin, Map.of("name", "新部门", "code", "HQ"), 409);
    call("POST", DEPARTMENTS_URL, admin, Map.of("name", "新部门", "code", "-bad"), 400);
    JsonNode created =
        result(call("POST", DEPARTMENTS_URL, admin, Map.of("name", "新部门", "parentId", rd), 201));
    assertEquals(String.format("D%04d", created.get("id").asLong()), created.get("code").asString());
    long id = created.get("id").asLong();
    JsonNode renamed =
        result(
            call(
                "PUT", url(DEPARTMENT_URL, id), admin, Map.of("name", "养护部", "parentId", rd), 200));
    assertEquals(created.get("code").asString(), renamed.get("code").asString(), "修改时保留原编码");
    call(
        "PUT",
        url(DEPARTMENT_URL, id),
        admin,
        Map.of("name", "综合办公室", "parentId", rd),
        409);
  }

}
