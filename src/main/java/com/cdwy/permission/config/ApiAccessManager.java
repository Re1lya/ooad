package com.cdwy.permission.config;

import com.cdwy.permission.service.port.error.ForbiddenException;
import com.cdwy.permission.service.port.rbac.AuthorizationUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.RequestPath;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * 接口授权（Spring Security {@link AuthorizationManager}）：按控制器方法登记的访问规则判断当前用户能否调用接口。
 *
 * <ul>
 *   <li>路径或 HTTP 方法没有对应的控制器方法：放行给 MVC，由它返回统一的 404（或 405 等）；
 *   <li>匿名请求：拒绝，由认证入口返回 401；
 *   <li>标注 {@link AppAccess} 的统一身份目录接口：按被调用应用的 API 资源授权，路径去掉 {@code /api/apps/{应用编码}} 前缀；
 *   <li>/api/me、工作台的 /api/system-info 与 /api/apps/{应用编码}/... 的其余接口：只要求登录；
 *   <li>标注 {@link BusinessAccess}（方法上优先，其次类上）的接口：按登记应用的 API 资源和用户的有效授权链判断；
 *   <li>没有登记访问规则的接口一律拒绝。
 * </ul>
 *
 * <p>拒绝时抛 {@link AccessDeniedException}，消息为用例给出的原因，由 {@link ApiSecurityErrors} 输出 403。
 */
final class ApiAccessManager implements AuthorizationManager<RequestAuthorizationContext> {
  private static final Logger log = LoggerFactory.getLogger(ApiAccessManager.class);
  private static final AuthorizationDecision GRANTED = new AuthorizationDecision(true);
  private static final AuthorizationDecision DENIED = new AuthorizationDecision(false);
  private final AuthorizationUseCase authorization;
  private final RequestMappingHandlerMapping handlers;

  ApiAccessManager(AuthorizationUseCase authorization, RequestMappingHandlerMapping handlers) {
    this.authorization = authorization;
    this.handlers = handlers;
  }

  @Override
  public AuthorizationResult authorize(
      Supplier<? extends Authentication> authentication, RequestAuthorizationContext context) {
    HttpServletRequest request = context.getRequest();
    HandlerMethod method = handler(request);
    if (method == null) return GRANTED;
    if (!(authentication.get().getPrincipal() instanceof CurrentUser user)) return DENIED;
    try {
      require(user, method, request.getMethod(), ApiRoutes.path(request));
    } catch (ForbiddenException denied) {
      throw new AccessDeniedException(denied.getMessage());
    }
    return GRANTED;
  }

  /** 按接口登记的访问规则授权，不通过时抛 {@link ForbiddenException}。 */
  private void require(CurrentUser user, HandlerMethod method, String verb, String route) {
    if (method.hasMethodAnnotation(AppAccess.class)) {
      String app = ApiRoutes.audience(route);
      authorization.requireApi(
          user.id(), app, verb, route.substring(("/api/apps/" + app).length()));
      return;
    }
    if (ApiRoutes.loginOnly(route)) return;
    BusinessAccess rule = method.getMethodAnnotation(BusinessAccess.class);
    if (rule == null) rule = method.getBeanType().getAnnotation(BusinessAccess.class);
    if (rule == null) {
      log.warn("拒绝访问未登记访问规则的接口 {} {}", verb, route);
      throw new ForbiddenException("此接口未登记访问规则");
    }
    authorization.requireApi(user.id(), rule.value(), verb, route);
  }

  /**
   * 处理该请求的控制器方法；路径、HTTP 方法或媒体类型不匹配时为 {@code null}，MVC 随后会按同样的匹配结果返回 404、405 等。
   *
   * <p>映射查找需要已解析的请求路径；查找结束后恢复请求原来的解析结果，不影响 DispatcherServlet。
   */
  private HandlerMethod handler(HttpServletRequest request) {
    RequestPath previous =
        ServletRequestPathUtils.hasParsedRequestPath(request)
            ? ServletRequestPathUtils.getParsedRequestPath(request)
            : null;
    ServletRequestPathUtils.parseAndCache(request);
    try {
      HandlerExecutionChain chain = handlers.getHandler(request);
      return chain != null && chain.getHandler() instanceof HandlerMethod method ? method : null;
    } catch (Exception unmatched) {
      return null;
    } finally {
      ServletRequestPathUtils.setParsedRequestPath(previous, request);
    }
  }
}
