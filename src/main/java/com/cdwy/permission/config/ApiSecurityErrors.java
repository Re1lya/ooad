package com.cdwy.permission.config;

import com.cdwy.permission.service.port.error.AuthenticationFailedException;
import com.cdwy.permission.service.port.error.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 认证、授权失败的响应：转成业务异常交给 MVC 的统一异常处理（{@code ApiExceptionHandler}），与控制器抛出同类异常时输出相同的 401
 * {@code UNAUTHORIZED}、403 {@code FORBIDDEN} 错误体。
 */
final class ApiSecurityErrors implements AuthenticationEntryPoint, AccessDeniedHandler {
  /** 匿名访问须登录的接口：与令牌缺失或无效时令牌校验给出的提示相同。 */
  static final String MISSING_TOKEN = "Token 无效或已过期，请重新登录";

  private final HandlerExceptionResolver resolver;

  ApiSecurityErrors(HandlerExceptionResolver resolver) {
    this.resolver = resolver;
  }

  /** 令牌校验失败时沿用校验给出的原因；匿名访问须登录的接口时提示重新登录。 */
  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure) {
    String message = failure instanceof BadCredentialsException ? failure.getMessage() : MISSING_TOKEN;
    resolver.resolveException(request, response, null, new AuthenticationFailedException(message));
  }

  /** 授权管理器拒绝时沿用用例给出的原因。 */
  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException denied) {
    resolver.resolveException(request, response, null, new ForbiddenException(denied.getMessage()));
  }
}
