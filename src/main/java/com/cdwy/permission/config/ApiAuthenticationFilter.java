package com.cdwy.permission.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 接口认证过滤器：Spring Security 过滤链中的 Bearer 令牌认证，作用于登录接口以外的 /api 请求。
 *
 * <ul>
 *   <li>响应一律加 {@code Cache-Control: no-store}；
 *   <li>带 {@code Authorization} 头时交给 {@link AuthenticationManager} 校验令牌、令牌面向的系统（aud）、账号状态与凭证版本。
 *       成功后把 {@link CurrentUser} 写入 SecurityContext 和请求属性，把用户 ID 写入日志 MDC（RequestLoggingFilter
 *       在请求结束时清空）；失败时清空 SecurityContext，由 {@link AuthenticationEntryPoint} 返回 401；
 *   <li>不带令牌时按匿名继续，是否需要登录由授权规则（{@link ApiAccessManager}）决定。
 * </ul>
 */
final class ApiAuthenticationFilter extends OncePerRequestFilter {
  private final AuthenticationManager authentication;
  private final AuthenticationEntryPoint unauthorized;
  private final SecurityContextHolderStrategy contexts =
      SecurityContextHolder.getContextHolderStrategy();

  ApiAuthenticationFilter(
      AuthenticationManager authentication, AuthenticationEntryPoint unauthorized) {
    this.authentication = authentication;
    this.unauthorized = unauthorized;
  }

  /**
   * 待认证的凭证。
   *
   * @param header 请求的 {@code Authorization} 头
   * @param audience 令牌应当面向的系统
   */
  record Bearer(String header, String audience) {}

  /** 只处理接口请求；登录接口不检查令牌。 */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !ApiRoutes.API.matches(request) || ApiRoutes.LOGIN.matches(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null) {
      Authentication result;
      try {
        Bearer bearer = new Bearer(header, ApiRoutes.audience(ApiRoutes.path(request)));
        result =
            authentication.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(bearer, null));
      } catch (AuthenticationException failure) {
        contexts.clearContext();
        unauthorized.commence(request, response, failure);
        return;
      }
      SecurityContext context = contexts.createEmptyContext();
      context.setAuthentication(result);
      contexts.setContext(context);
      CurrentUser user = (CurrentUser) result.getPrincipal();
      request.setAttribute(CurrentUser.class.getName(), user);
      MDC.put("userId", String.valueOf(user.id()));
    }
    chain.doFilter(request, response);
  }
}
