package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

/** FR-37 浏览器跨域 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr37AppCorsTests extends IdentityTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-37 来源地址须完全一致：http://course.example 放行，换端口或换成 https 都被拒绝")
  protected void FR37_originMustMatchExactly() throws Exception {
    for (String origin : List.of("http://course.example:8080", "https://course.example"))
      mvc.perform(
              options(url(CPM_PERMISSION_URL, "MCO"))
                  .header("Origin", origin)
                  .header("Access-Control-Request-Method", "GET"))
          .andExpect(status().isForbidden());
    mvc.perform(
            options(url(CPM_PERMISSION_URL, "MCO"))
                .header("Origin", "http://course.example")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isOk());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-37 配置内的课程源可携带 Authorization 直连")
  protected void FR37_corsAllowsConfiguredOrigins() throws Exception {
    mvc.perform(
            options(url(CPM_PERMISSION_URL, "MCO"))
                .header("Origin", "http://course.example")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://course.example"))
        .andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.containsStringIgnoringCase("authorization")))
        .andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("GET")));
    mvc.perform(
            get(url(CPM_PERMISSION_URL, "MCO"))
                .header("Origin", "http://course.example")
                .header("Authorization", "Bearer " + teacher))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://course.example"));
    mvc.perform(
            options(CPM_DEPARTMENTS_URL)
                .header("Origin", "http://evil.example")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden());
    mvc.perform(
            options(USERS_URL)
                .header("Origin", "http://course.example")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  /** 配置外来源无法完成 CORS 预检。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-37 配置外来源无法完成 CORS 预检")
  protected void FR37_unregisteredOriginCannotPreflight() throws Exception {
    mvc.perform(options(CPM_DEPARTMENTS_URL)
            .header("Origin", "http://unregistered.example")
            .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-37 跨域预检不需要令牌；跨域请求未登录时返回 401 并带跨域响应头，课程前端能读到错误")
  protected void FR37_preflightNeedsNoTokenAndFailuresStayReadable() throws Exception {
    mvc.perform(
            options(url(APP_ME_URL, CPM))
                .header(HttpHeaders.ORIGIN, COURSE_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, COURSE_ORIGIN));
    MvcResult denied =
        mvc.perform(get(url(APP_ME_URL, CPM)).header(HttpHeaders.ORIGIN, COURSE_ORIGIN))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, COURSE_ORIGIN))
            .andReturn();
    assertEquals("UNAUTHORIZED", body(denied).get("code").asString());
  }

}
