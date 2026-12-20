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

/** FR-23 RBAC1 核心双实现 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr23Rbac1DualStrategyTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-23 不配置设计路线时按默认的 structured 装配，配置 ddd 时为 ddd；系统信息报告实际装载的路线和授权模型 RBAC2，没有任何授权的普通用户也能在工作台看到")
  protected void FR23_defaultStrategyIsStructured() throws Exception {
    JsonNode info = result(call("GET", "/api/system-info", employee, null, 200));
    assertEquals(strategy(), info.get("backendStrategy").asString());
    assertEquals(strategy(), info.get("modules").get("hierarchy").asString());
    assertEquals(strategy(), info.get("modules").get("duties").asString());
    assertEquals("RBAC2", info.get("authorizationModel").asString());
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-23 没有令牌不能查看实际装载的路线")
  protected void FR23_strategyNeedsLogin() throws Exception {
    call("GET", "/api/system-info", null, null, 401);
  }

}
