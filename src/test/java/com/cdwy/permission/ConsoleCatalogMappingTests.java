package com.cdwy.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cdwy.permission.service.auth.ConsoleCatalog;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** FR-38：两个入口执行相同操作时，内置 API 应同时接受两个入口的按钮权限。 */
class ConsoleCatalogMappingTests {
  @ParameterizedTest
  @ValueSource(strings = {"PUT", "DELETE"})
  void FR38_sharedActionsAcceptBothPagePermissions(String method) {
    assertEquals(Set.of("rbac.users.write", "rbac.grants.write"),
        grantedBy(method, "/api/users/{userId}/roles/{roleId}"));
    assertEquals(Set.of("rbac.permissions.write", "rbac.resources.write"),
        grantedBy(method, "/api/permissions/{id}/resources/{resourceId}"));
  }

  @Test
  void FR38_readOnlyPagesCanLoadTheirApplicationScope() {
    for (String view : Set.of("rbac.roles", "rbac.hierarchy", "rbac.effective")) {
      assertTrue(grantedBy("GET", "/api/systems").contains(view), view);
    }
    assertTrue(grantedBy("GET", "/api/roles/{roleId}/permissions").contains("rbac.roles"));
    assertTrue(grantedBy("GET", "/api/roles/{roleId}/effective-permissions").contains("rbac.roles"));
    assertTrue(grantedBy("GET", "/api/roles").contains("rbac.effective"));
    for (String path : Set.of("/api/users", "/api/users/{id}", "/api/users/{userId}/roles",
        "/api/users/{userId}/permission-origins")) {
      assertTrue(grantedBy("GET", path).contains("rbac.grants"), path);
    }
  }

  /** 读取指定接口登记的按钮权限。 */
  private Set<String> grantedBy(String method, String path) {
    return ConsoleCatalog.APIS.stream()
        .filter(api -> api.method().equals(method) && api.path().equals(path))
        .findFirst().map(api -> Set.copyOf(api.grantedBy())).orElseThrow();
  }
}
