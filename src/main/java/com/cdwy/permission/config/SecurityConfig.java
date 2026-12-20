package com.cdwy.permission.config;

import com.cdwy.permission.service.port.auth.AuthenticationUseCase;
import com.cdwy.permission.service.port.data.AuthData;
import com.cdwy.permission.service.port.error.AuthenticationFailedException;
import com.cdwy.permission.service.port.rbac.AuthorizationUseCase;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Spring Security 配置：BCrypt 密码编码器，以及无状态、基于 Bearer 令牌的接口过滤链。
 *
 * <p>接口请求在过滤链中依次经过：
 *
 * <ol>
 *   <li>CorsFilter：/api/apps/** 按 {@code permission.cors.allowed-origins} 放行跨域来源，预检请求不需要令牌；
 *   <li>{@link ApiAuthenticationFilter}：用 {@link #authenticationManager} 校验 Bearer 令牌，失败返回 401；
 *   <li>AuthorizationFilter：控制台登录与接入应用登录公开，其余接口由 {@link ApiAccessManager} 按登记的访问规则做 RBAC 授权，
 *       失败返回 403。
 * </ol>
 *
 * <p>401、403 由 {@link ApiSecurityErrors} 交给统一异常处理，输出 {@code {code, message}}。/api 以外的路径（前端静态文件、
 * 健康检查）不需要令牌。
 */
@Configuration
public class SecurityConfig {
  /** 账号密码使用 BCrypt 散列。 */
  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /**
   * 把令牌校验用例适配为 Spring Security 的认证管理器：通过时主体为 {@link CurrentUser}；不通过时抛 {@link
   * BadCredentialsException}，消息即用例给出的原因。
   */
  @Bean
  AuthenticationManager authenticationManager(AuthenticationUseCase auth) {
    return candidate -> {
      ApiAuthenticationFilter.Bearer bearer = (ApiAuthenticationFilter.Bearer) candidate.getPrincipal();
      AuthData.Identity user;
      try {
        user = auth.resolve(bearer.header(), bearer.audience());
      } catch (AuthenticationFailedException failure) {
        throw new BadCredentialsException(failure.getMessage());
      }
      return UsernamePasswordAuthenticationToken.authenticated(
          new CurrentUser(user.id(), user.administrator()), null, List.of());
    };
  }

  /** 无状态过滤链：不创建服务端会话，不使用 Cookie、表单或 HTTP Basic 认证。 */
  @Bean
  SecurityFilterChain security(
      HttpSecurity http,
      AuthenticationManager authenticationManager,
      AuthorizationUseCase authorization,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlers,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptions,
      @Value("${permission.cors.allowed-origins:}") String allowedOrigins)
      throws Exception {
    ApiSecurityErrors errors = new ApiSecurityErrors(exceptions);
    return http.csrf(c -> c.disable())
        .requestCache(c -> c.disable())
        .formLogin(c -> c.disable())
        .httpBasic(c -> c.disable())
        .logout(c -> c.disable())
        .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .cors(c -> c.configurationSource(cors(allowedOrigins)))
        .exceptionHandling(c -> c.authenticationEntryPoint(errors).accessDeniedHandler(errors))
        .addFilterBefore(
            new ApiAuthenticationFilter(authenticationManager, errors),
            AnonymousAuthenticationFilter.class)
        .authorizeHttpRequests(
            rules ->
                rules
                    .requestMatchers(ApiRoutes.LOGIN)
                    .permitAll()
                    .requestMatchers(ApiRoutes.API)
                    .access(new ApiAccessManager(authorization, handlers))
                    .requestMatchers(new NegatedRequestMatcher(ApiRoutes.API))
                    .permitAll())
        .build();
  }

  /**
   * 课程前端等接入应用在浏览器里直连 /api/apps/**：来源取 {@code permission.cors.allowed-origins}（逗号分隔，空白项忽略），未配置时不开放跨域。
   */
  private static CorsConfigurationSource cors(String allowedOrigins) {
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    List<String> origins =
        Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(origin -> !origin.isEmpty())
            .toList();
    if (origins.isEmpty()) return source;
    CorsConfiguration rule = new CorsConfiguration();
    rule.setAllowedOrigins(origins);
    rule.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
    rule.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
    rule.setMaxAge(1800L);
    source.registerCorsConfiguration("/api/apps/**", rule);
    return source;
  }
}
