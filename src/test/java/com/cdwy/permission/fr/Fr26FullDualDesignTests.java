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

/** FR-26 全业务双设计 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr26FullDualDesignTests extends ConsoleTestSupport {
  /** FR-26：两种配置均对外报告真实装载模式，防止部分服务静默回退。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 NFR-06 两种配置下全部业务模块都报告实际装载的设计路线")
  protected void FR26_allBusinessModulesReportSelectedStrategy() throws Exception {
    String selected = environment.getProperty("app.backend-strategy", "structured");
    for (String module :
        java.util.List.of(
            "users",
            "departments",
            "systems",
            "roles",
            "permissions",
            "resources",
            "authorization",
            "hierarchy",
            "authentication",
            "directorySync",
            "identity",
            "duties")) {
      mvc.perform(get(SYSTEM_INFO_URL).header("Authorization", "Bearer " + admin))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.modules." + module).value(selected));
    }
  }

}
