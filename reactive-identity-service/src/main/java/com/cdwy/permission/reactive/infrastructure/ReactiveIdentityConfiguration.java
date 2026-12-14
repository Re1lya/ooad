package com.cdwy.permission.reactive.infrastructure;

import com.cdwy.permission.reactive.domain.IdentityFailure;
import com.cdwy.permission.reactive.domain.IdentityRepository;
import com.cdwy.permission.reactive.domain.IdentityRepository.Resource;
import com.cdwy.permission.reactive.domain.Integrity;
import com.cdwy.permission.reactive.domain.RichAccount;
import com.cdwy.permission.reactive.domain.RichApplication;
import com.cdwy.permission.reactive.domain.RichRoleGraph;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.ServerAuthenticationEntryPointFailureHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

/** 组装领域协作与无状态的响应式访问边界。 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class ReactiveIdentityConfiguration {
  private static final String APPLICATION_ROUTE = "/api/apps/{systemCode}/auth/**";
  private static final String MENU_ROUTE = "/api/me/menu";
  private static final String MALFORMED = "Token 无效或已过期，请重新登录";
  private static final String WRONG_AUDIENCE = "令牌不适用于当前系统，请重新登录";
  private static final String INVALID_ACCOUNT = "账号或凭证已失效，请重新登录";
  private static final PathPattern APP_PATH = PathPatternParser.defaultInstance.parse(APPLICATION_ROUTE);

  @Bean
  Integrity integrity(@Value("${permission.aes.key}") String aes, @Value("${permission.hmac.key}") String hmac) {
    return new SharedIntegrity(aes, hmac);
  }

  @Bean
  RichAccount richAccount(IdentityRepository repository, Integrity integrity) {
    return new RichAccount(repository, integrity, Clock.systemUTC());
  }

  @Bean
  RichApplication richApplication(IdentityRepository repository, Integrity integrity) {
    return new RichApplication(repository, new RichRoleGraph(repository, integrity), (resources, path) -> {
      PathContainer target = PathContainer.parsePath(path);
      return resources.stream().filter(resource -> "GET".equals(resource.method()))
          .map(resource -> new MatchedResource(resource, PathPatternParser.defaultInstance.parse(resource.path())))
          .filter(resource -> resource.pattern().matches(target))
          .min((first, second) -> PathPattern.SPECIFICITY_COMPARATOR.compare(first.pattern(), second.pattern()))
          .map(MatchedResource::resource);
    });
  }

  /** 接口令牌每次读取账号，即使客户端传入 Cookie 也不从会话恢复身份。 */
  @Bean
  SecurityWebFilterChain identitySecurity(ServerHttpSecurity http, RichAccount accounts, ObjectMapper json,
      @Value("${permission.jwt.secret}") String secret) {
    JwtParser parser = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).build();
    NoOpServerSecurityContextRepository context = NoOpServerSecurityContextRepository.getInstance();
    ServerAuthenticationEntryPoint unauthorized = (exchange, failure) -> reply(exchange, json,
        HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", failure instanceof BadCredentialsException ? failure.getMessage() : MALFORMED);
    ReactiveAuthenticationManager manager = candidate -> {
      Verified identity = (Verified) candidate.getPrincipal();
      return accounts.authenticate(identity.id(), identity.version())
          .onErrorMap(IdentityFailure.class, failure -> new BadCredentialsException(INVALID_ACCOUNT))
          .map(user -> UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    };
    AuthenticationWebFilter authentication = new AuthenticationWebFilter(manager);
    authentication.setSecurityContextRepository(context);
    authentication.setRequiresAuthenticationMatcher(ServerWebExchangeMatchers.pathMatchers(
        HttpMethod.GET, APPLICATION_ROUTE, MENU_ROUTE));
    authentication.setAuthenticationFailureHandler(new ServerAuthenticationEntryPointFailureHandler(unauthorized));
    authentication.setServerAuthenticationConverter(exchange -> Mono.fromSupplier(() -> {
      PathPattern.PathMatchInfo match = APP_PATH.matchAndExtract(exchange.getRequest().getPath().pathWithinApplication());
      String audience = match == null ? "rbac" : match.getUriVariables().get("systemCode");
      Verified identity = readToken(parser, exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION), audience);
      return UsernamePasswordAuthenticationToken.unauthenticated(identity, null);
    }));
    return http.securityContextRepository(context)
        .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
        .csrf(ServerHttpSecurity.CsrfSpec::disable)
        .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
        .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
        .logout(ServerHttpSecurity.LogoutSpec::disable)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized)
            .accessDeniedHandler((exchange, failure) -> reply(exchange, json,
                HttpStatus.FORBIDDEN, "FORBIDDEN", "此接口未登记访问规则")))
        .authorizeExchange(rules -> rules
            .pathMatchers(HttpMethod.GET, "/actuator/health").permitAll()
            .pathMatchers(HttpMethod.GET, APPLICATION_ROUTE, MENU_ROUTE).authenticated()
            .anyExchange().denyAll())
        .addFilterAt(authentication, SecurityWebFiltersOrder.AUTHENTICATION).build();
  }

  /** 只接受 MVC 可签发且仍有效的令牌，审核目标系统后才读取数据库。 */
  private static Verified readToken(JwtParser parser, String header, String audience) {
    if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
      throw new BadCredentialsException(MALFORMED);
    }
    Claims claims;
    long id;
    Number version;
    try {
      claims = parser.parseSignedClaims(header.substring(7).trim()).getPayload();
      id = Long.parseLong(claims.getSubject());
      version = claims.get("cv", Number.class);
      if (id < 1 || version == null || claims.getAudience() == null || claims.getAudience().isEmpty()
          || claims.getIssuedAt() == null || claims.getExpiration() == null
          || claims.getIssuedAt().toInstant().isAfter(Clock.systemUTC().instant())
          || !claims.getExpiration().after(claims.getIssuedAt())) throw new IllegalArgumentException();
    } catch (JwtException | IllegalArgumentException error) {
      throw new BadCredentialsException(MALFORMED);
    }
    if (!claims.getAudience().contains(audience)) throw new BadCredentialsException(WRONG_AUDIENCE);
    return new Verified(id, version.longValue());
  }

  private static Mono<Void> reply(ServerWebExchange exchange, ObjectMapper json,
      HttpStatus status, String code, String message) {
    exchange.getResponse().setStatusCode(status);
    exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
    byte[] body = json.writeValueAsBytes(Map.of("code", code, "message", message));
    return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
  }

  /** 验签之后仅保留账号和凭证版本。 */
  private record Verified(long id, long version) {}

  /** 已解析的 API 资源路径。 */
  private record MatchedResource(Resource resource, PathPattern pattern) {}
}
