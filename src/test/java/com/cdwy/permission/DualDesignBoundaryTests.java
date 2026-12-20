package com.cdwy.permission;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.service.ddd.domain.model.*;
import com.cdwy.permission.service.ddd.domain.repository.AssignmentRepository.Link;
import com.cdwy.permission.service.port.error.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.LongStream;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** FR-26：无需 Spring 的领域规则和架构边界回归，不伪装真实 MySQL 验证。 */
class DualDesignBoundaryTests {
  /** 应用层不允许通过导入或全限定名绕过仓储端口。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 NFR-04 DDD 应用层与领域层不依赖 JPA、实体与持久化适配器")
  void FR26_applicationAndDomainHaveNoPersistenceDependencies() throws Exception {
    for (String directory : java.util.List.of("application", "domain")) {
      try (java.util.stream.Stream<Path> paths =
          Files.walk(Path.of("src/main/java/com/cdwy/permission/service/ddd/" + directory))) {
        for (Path source : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
          String content = Files.readString(source);
          for (String forbidden :
              java.util.List.of(
                  "com.cdwy.permission.repository.",
                  "com.cdwy.permission.entity.",
                  "jakarta.persistence.",
                  "org.springframework.data.",
                  "infrastructure.persistence"))
            assertFalse(content.contains(forbidden), source + " depends on " + forbidden);
        }
      }
    }
  }

  /** HTTP 表现只依赖用例端口，不能选到固定的结构化实现。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 NFR-04 Controller 只依赖用例端口，不依赖结构化实现或实体")
  void FR26_httpBoundaryDependsOnPorts() throws Exception {
    try (java.util.stream.Stream<Path> paths =
        Files.walk(Path.of("src/main/java/com/cdwy/permission/controller"))) {
      for (Path source : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
        String content = Files.readString(source);
        assertFalse(
            content.matches(
                "(?s).*import"
                    + " com\\.cdwy\\.permission\\.service\\.(user|role|organization|system|resource|permission|auth|rbac)\\..*"),
            source.toString());
        assertFalse(content.contains("com.cdwy.permission.entity."), source.toString());
      }
    }
  }

  /** 期限规则不依赖数据库：截止日当天可用，次日零点（策略时区）起失效，超过上限被拒绝。 */
  @Test
  @Tag("边界值")
  @Tag("异常")
  @DisplayName("FR-26 有效期包含截止日当天，次日零点起失效，超过上限返回 ACCESS_WINDOW_INVALID")
  void FR26_expiryIncludesLastDayAndExcludesFollowingMidnight() {
    AccessWindow window =
        new AccessWindow(7, 3, ZoneId.of("Asia/Shanghai"), LocalDate.of(2026, 11, 18));
    Account account = new Account();
    account.setId(9L);
    account.profile("临时人员", null, Account.TEMPORARY, LocalDate.of(2026, 11, 21), window);
    assertTrue(account.usable(Instant.parse("2026-11-21T15:59:59Z")));
    assertFalse(account.usable(Instant.parse("2026-11-21T16:00:00Z")));
    InvalidDataException tooLong =
        assertThrows(
            InvalidDataException.class,
            () -> window.expiry(Account.TEMPORARY, LocalDate.of(2026, 11, 22)));
    assertEquals("ACCESS_WINDOW_INVALID", tooLong.getCode());
  }

  /** 重复停用不重复递增凭证版本，重新启用仍不恢复旧 Token。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 停用、启用与重置密码轮换凭证版本，重复停用不重复递增")
  void FR26_accountStateAndPasswordRotateCredentialVersion() {
    Account account = new Account();
    account.setId(9L);
    account.changeStatus(1L, false);
    assertEquals(1, account.getCredentialVersion());
    account.changeStatus(1L, false);
    assertEquals(1, account.getCredentialVersion());
    account.changeStatus(1L, true);
    assertEquals(2, account.getCredentialVersion());
    account.resetPassword("encoded-fixture");
    assertEquals(3, account.getCredentialVersion());
    assertThrows(ForbiddenException.class, () -> account.changeStatus(9L, false));
  }

  /** 管理员身份不能通过改为外部人员或删除账号移除。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-26 管理员身份不能通过改为外部人员或删除账号移除")
  void FR26_adminIdentityCannotBeRemovedByChangingPersonType() {
    Account account = new Account();
    account.setAdministrator(true);
    account.setId(1L);
    assertThrows(
        ForbiddenException.class,
        () ->
            account.profile(
                "管理员",
                null,
                Account.EXTERNAL,
                LocalDate.of(2026, 11, 19),
                new AccessWindow(7, 3, ZoneOffset.UTC, LocalDate.of(2026, 11, 18))));
    assertThrows(ForbiddenException.class, () -> account.assertDeletable(2L));
  }

  /** 既有边重复提交幂等，停用角色仅阻止新增边。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-18 既有继承边幂等，停用角色不能建立新边")
  void FR18_existingEdgeRemainsIdempotentAfterRoleIsDisabled() {
    AccessRole parent = role(1L);
    AccessRole child = role(2L);
    child.changeStatus(false, false);
    RoleGraph graph = RoleGraph.from(List.of(parent, child), List.of(new Link(1L, 2L)));
    assertFalse(graph.shouldInherit(parent, child));
    InvalidDataException rejected = assertThrows(InvalidDataException.class,
        () -> graph.shouldInherit(child, parent));
    assertEquals("ROLE_DISABLED", rejected.getCode());
  }

  /** 停用只阻断授权路径，防环仍检查经过停用节点的显式边。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-18 不允许经过停用中间角色形成继承环")
  void FR18_cycleCheckIncludesDisabledIntermediateRole() {
    AccessRole first = role(1L);
    AccessRole middle = role(2L);
    AccessRole last = role(3L);
    middle.changeStatus(false, false);
    RoleGraph graph = RoleGraph.from(List.of(first, middle, last),
        List.of(new Link(1L, 2L), new Link(2L, 3L)));
    InvalidDataException rejected = assertThrows(InvalidDataException.class,
        () -> graph.shouldInherit(last, first));
    assertEquals("ROLE_INHERITANCE_CYCLE", rejected.getCode());
  }

  /** NFR-04：领域层是普通 Java 对象，职责约束策略由配置层装配。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 NFR-04 DDD 领域层不依赖 Spring，职责约束策略由配置层装配")
  void FR26_domainHasNoSpringDependencies() throws Exception {
    try (java.util.stream.Stream<Path> paths =
        Files.walk(Path.of("src/main/java/com/cdwy/permission/service/ddd/domain"))) {
      for (Path source : paths.filter(p -> p.toString().endsWith(".java")).toList())
        assertFalse(Files.readString(source).contains("org.springframework"), source.toString());
    }
  }

  /** 规则参数由聚合与对应类型的策略检查。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-40 职责约束参数：类型或范围未知、成员为空引用或重复、超过 500 个成员、上限或成员个数不合类型都返回 INVALID_RULE")
  void FR40_ruleParametersAreCheckedByKind() {
    ConstraintPolicy policy = policy();
    List<Long> two = List.of(1L, 2L), three = List.of(1L, 2L, 3L);
    List<Executable> rejected =
        List.of(
            () -> policy.define("SOD", "ROLE", null, two),
            () -> policy.define(null, "ROLE", null, two),
            () -> policy.define("SSD", "GROUP", null, two),
            () -> policy.define("SSD", null, null, two),
            () -> policy.define("SSD", "ROLE", null, null),
            () -> policy.define("SSD", "ROLE", null, Arrays.asList(1L, null)),
            () -> policy.define("SSD", "ROLE", null, List.of(1L, 1L)),
            () -> policy.define("SSD", "ROLE", null, LongStream.rangeClosed(1, 501).boxed().toList()),
            () -> policy.define("SSD", "ROLE", null, List.of(1L)),
            () -> policy.define("SSD", "ROLE", 0, three),
            () -> policy.define("SSD", "ROLE", 3, three),
            () -> policy.define("SSD", "USERS", null, two),
            () -> policy.define("LIMIT", "ROLE", null, List.of()),
            () -> policy.define("LIMIT", "ROLE", 0, List.of()),
            () -> policy.define("LIMIT", "USERS", 5, List.of()),
            () -> policy.define("REQUIRES", "ROLE", null, three),
            () -> policy.define("REQUIRES", "USERS", null, two));
    for (Executable call : rejected)
      assertEquals("INVALID_RULE", assertThrows(InvalidDataException.class, call).getCode());
    assertEquals(2, policy.define("SSD", "ROLE", 2, three).getMaximum());
    assertEquals(500, policy.define("SSD", "ROLE", 1, LongStream.rangeClosed(1, 500).boxed().toList()).getMembers().size());
    assertTrue(policy.define("SSD", "PERMISSION", null, two).targetsPermissions());
    assertFalse(policy.define("LIMIT", "PERMISSION", 3, List.of(1L)).targetsPermissions());
    assertTrue(policy.define("REQUIRES", "PERMISSION", null, two).getEnabled());
  }

  /** 互斥权限按用户合并计数：单个角色不超过上限，合并后超过也拒绝。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-42 互斥权限按用户全部角色合并计数：上限 2 时持有 2 个允许，经继承得到第 3 个即拒绝")
  void FR42_separationCountsMergedPermissionsUpToLimit() {
    ConstraintPolicy policy = policy();
    ConstraintRule rule = policy.define("SSD", "PERMISSION", 2, List.of(11L, 12L, 13L));
    ConstraintSet snapshot = new ConstraintSet();
    for (long id = 1; id <= 3; id++) {
      snapshot.role(id, true);
      snapshot.grant(id, id + 10, true);
    }
    snapshot.assign(7L, 1L);
    snapshot.assign(7L, 2L);
    policy.enforce(List.of(rule), snapshot);
    snapshot.inherit(2L, 3L);
    ConflictException rejected =
        assertThrows(ConflictException.class, () -> policy.enforce(List.of(rule), snapshot));
    assertEquals("RBAC_MUTUAL_EXCLUSION", rejected.getCode());
    rule.changeStatus(false);
    policy.enforce(List.of(rule), snapshot);
  }

  /** 与配置层相同的三种策略。 */
  private ConstraintPolicy policy() {
    return new ConstraintPolicy(List.of(new Cardinality(), new SeparationOfDuty(), new Prerequisite()));
  }

  /** 创建纯领域角色，无持久化依赖。 */
  private AccessRole role(Long id) {
    AccessRole role = new AccessRole();
    role.setId(id);
    return role;
  }
}
