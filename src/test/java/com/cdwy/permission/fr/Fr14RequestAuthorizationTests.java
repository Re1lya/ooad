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

/** FR-14 真实请求鉴权 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr14RequestAuthorizationTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-14 角色、权限、接口绑定缺一不可，新授权无需重新登录即生效")
  protected void FR14_rolePermissionAndApiBindingAreAllNecessaryAndNewGrantsWorkWithoutRelogin() throws Exception {
    demo(403);
    call("PUT", url(USER_ROLE_URL, user, role), admin, null, 204);
    demo(403);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    demo(403);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    demo(200);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-12 FR-14 接口不能跨应用绑定，鉴权按最具体的路径匹配且不能绕过")
  protected void FR14_apiResourcesCannotBindAcrossApplicationsOrBypassMoreSpecificRoute() throws Exception {
    grant();
    long other = create(SYSTEMS_URL, Map.of("code", "other", "name", "其他"));
    long otherApi =
        create(
            RESOURCES_URL,
            Map.of("systemId", other, "name", "其他接口", "method", "GET", "path", "/api/other"));
    call("PUT", url(PERMISSION_RESOURCE_URL, button, otherApi), admin, null, 400);
    long variable =
        create(
            RESOURCES_URL,
            Map.of(
                "systemId",
                system,
                "name",
                "泛化路径",
                "method",
                "GET",
                "path",
                "/api/demo/{anything}"));
    call("PUT", url(PERMISSION_RESOURCE_URL, button, variable), admin, null, 204);
    call("DELETE", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    demo(403);
    call("PUT", url(PERMISSION_RESOURCE_URL, button, resource), admin, null, 204);
    demo(200);
    // Disabling an exact resource must not fall back to an authorized broader pattern.
    call("PUT", url(RESOURCE_STATUS_URL, resource), admin, Map.of("active", false), 200);
    demo(403);
    call("PUT", url(RESOURCE_STATUS_URL, resource), admin, Map.of("active", true), 200);
    demo(200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-14 授权链完整时放行；停用链上唯一的 API 资源立即拒绝，重新启用后恢复")
  protected void FR14_singleResourceInChain() throws Exception {
    grantDemo();
    call("GET", DEMO_COURSES_URL, employee, null, 200);
    call("PUT", url(RESOURCE_STATUS_URL, resource), admin, Map.of("active", false), 200);
    call("GET", DEMO_COURSES_URL, employee, null, 403);
    call("PUT", url(RESOURCE_STATUS_URL, resource), admin, Map.of("active", true), 200);
    call("GET", DEMO_COURSES_URL, employee, null, 200);
  }

}
