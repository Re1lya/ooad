package com.cdwy.permission.config;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/** 接口路由约定：哪些请求是接口、哪些是登录接口，令牌面向的系统，以及只需登录即可访问的接口。 */
final class ApiRoutes {
  /** 全部接口请求。 */
  static final RequestMatcher API = pathPattern("/api/**");

  /** 控制台登录与接入应用登录，不需要令牌。 */
  static final RequestMatcher LOGIN =
      new OrRequestMatcher(pathPattern("/api/auth/login"), pathPattern("/api/apps/*/auth/login"));

  private ApiRoutes() {}

  /** 去掉上下文路径后的请求路径，与 API 资源登记的路径同一形式。 */
  static String path(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }

  /** 令牌面向的系统：/api/apps/{应用编码}/... 为该应用，其余接口为权限系统自身（{@link BusinessAccess#CONSOLE}）。 */
  static String audience(String route) {
    if (!route.startsWith("/api/apps/")) return BusinessAccess.CONSOLE;
    String rest = route.substring("/api/apps/".length());
    int slash = rest.indexOf('/');
    return slash < 0 ? rest : rest.substring(0, slash);
  }

  /** 只需登录即可访问的接口：个人接口、工作台的系统信息与接入应用接口。 */
  static boolean loginOnly(String route) {
    return route.equals("/api/me")
        || route.startsWith("/api/me/")
        || route.equals("/api/system-info")
        || route.startsWith("/api/apps/");
  }
}
