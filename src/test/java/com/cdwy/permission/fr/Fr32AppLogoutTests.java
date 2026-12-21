package com.cdwy.permission.fr;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MvcResult;

/** FR-32 接入应用退出 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr32AppLogoutTests extends IdentityTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-32 已登录用户成功退出后能重新登录")
  protected void FR32_logoutInvalidatesIssuedTokens() throws Exception {
    MvcResult out = call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    assertEquals(0, out.getResponse().getContentLength());
    call("GET", CPM_ME_URL, teacher, null, 401);
    call("POST", CPM_LOGOUT_URL, null, null, 401);
    String again = appLogin("SG000001", List.of(CPM));
    call("GET", CPM_ME_URL, again, null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-32 同一应用里有两个令牌时，用其中一个退出，另一个也失效")
  protected void FR32_logoutEndsEveryTokenOfTheApplication() throws Exception {
    String second = appLogin("SG000001", List.of(CPM));
    call("POST", CPM_LOGOUT_URL, teacher, null, 204);
    call("GET", CPM_ME_URL, second, null, 401);
  }

  /** 没有 Bearer 令牌不能调用退出接口。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-32 没有 Bearer 令牌不能调用退出接口")
  protected void FR32_anonymousLogoutIsRejected() throws Exception {
    call("POST", CPM_LOGOUT_URL, null, null, 401);
    call("GET", CPM_ME_URL, teacher, null, 200);
  }

}
