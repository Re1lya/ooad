package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import org.junit.jupiter.api.*;

/** FR-20 继承访问边界 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr20InheritanceAccessBoundaryTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-20 普通用户只能经本人接口查来源：即使在管理接口上填自己的编号也返回 403")
  protected void FR20_ownIdOnAdministratorRouteIsStillForbidden() throws Exception {
    call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200);
    call("GET", url(USER_ORIGINS_URL, user), employee, null, 403);
    call("GET", url(USER_ORIGINS_URL, user), admin, null, 200);
  }

  /** FR-20：普通用户仅能读取自身来源，不能修改继承或查看他人。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-20 普通用户不能维护或预览管理员角色")
  protected void FR20_authorizationBoundaryAndPreview() throws Exception {
    long manager = role("manager");
    edge(manager, role, "PUT", 204);
    call("PUT", url(ROLE_PERMISSION_URL, role, button), admin, null, 204);
    assertEquals(
        1,
        result(call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, manager), admin, null, 200))
            .size());
    call("GET", ROLE_HIERARCHY_URL, employee, null, 403);
    call("PUT", url(ROLE_INHERIT_URL, role, manager), employee, null, 403);
    call("DELETE", url(ROLE_INHERIT_URL, manager, role), employee, null, 403);
    call("GET", url(USER_PERMISSION_ORIGINS_URL, user), employee, null, 403);
    call("GET", url(ROLE_EFFECTIVE_PERMISSIONS_URL, manager), employee, null, 403);
    call("GET", MY_PERMISSION_ORIGINS_URL, null, null, 401);
    call("GET", url(USER_PERMISSION_ORIGINS_URL, 999999), admin, null, 404);
  }

  /** 本人允许读取自己的直接授权来源。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-20 本人允许读取自己的直接授权来源")
  protected void FR20_memberReadsOwnOrigins() throws Exception {
    grant(url(USER_ROLE_URL, user, role), null);
    grant(url(ROLE_PERMISSION_URL, role, button), null);
    assertEquals(1, result(call("GET", MY_PERMISSION_ORIGINS_URL, employee, null, 200)).size());
  }

}
