package com.cdwy.permission.fr;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpMethod;

/** FR-02 本人身份与改密 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr02ProfileAndPasswordTests extends ConsoleTestSupport {
  @Test
  @Tag("等价类")
  @Tag("异常")
  @DisplayName("FR-02 改密后本人全部旧令牌失效，旧密码不能再登录")
  protected void FR02_passwordChangeInvalidatesOldTokens() throws Exception {
    call(
        "PUT",
        MY_PASSWORD_URL,
        employee,
        Map.of("currentPassword", "wrong", "newPassword", "New-Password!2026"),
        401);
    call(
        "PUT",
        MY_PASSWORD_URL,
        employee,
        Map.of("currentPassword", PASSWORD, "newPassword", "New-Password!2026"),
        204);
    call("GET", ME_URL, employee, null, 401);
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", PASSWORD), 401);
    call("GET", ME_URL, login("worker", "New-Password!2026"), null, 200);
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-02 新密码边界：8 个字符且三类字符可以，7 个字符或只有两类字符拒绝；72 字节可以，73 字节拒绝")
  protected void FR02_passwordPolicyBoundaries() throws Exception {
    String current = PASSWORD;
    String token = employee;
    assertEquals("PASSWORD_POLICY_VIOLATION", changePassword(token, current, "Abcde1!", 400));
    assertEquals("PASSWORD_POLICY_VIOLATION", changePassword(token, current, "abcdefgh1", 400));
    changePassword(token, current, "Abcdef1!", 204);
    current = "Abcdef1!";
    token = login("worker", current);
    String bytes73 = "Aa1!" + "a".repeat(69);
    assertEquals("PASSWORD_POLICY_VIOLATION", changePassword(token, current, bytes73, 400));
    String bytes72 = "Aa1!" + "a".repeat(68);
    changePassword(token, current, bytes72, 204);
    call("GET", ME_URL, login("worker", bytes72), null, 200);
  }

  /** FR-02：改密码时原密码错误视为凭证错误，新密码须满足密码策略。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-02 本人改密：原密码错误返回 UNAUTHORIZED，新密码太弱返回 PASSWORD_POLICY_VIOLATION")
  protected void FR02_passwordChangeCodes() throws Exception {
    expectError(
        HttpMethod.PUT,
        ME_PASSWORD_URL,
        workerToken,
        Map.of("currentPassword", "Wrong-2026!", "newPassword", "Changed-2026!"),
        401,
        "UNAUTHORIZED");
    expectError(
        HttpMethod.PUT,
        ME_PASSWORD_URL,
        workerToken,
        Map.of("currentPassword", PASSWORD, "newPassword", "abcdefgh"),
        400,
        "PASSWORD_POLICY_VIOLATION");
  }

}
