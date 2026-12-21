package com.cdwy.permission.fr;

import static org.junit.jupiter.api.Assertions.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;

/** FR-44 密码散列与敏感字段加密 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr44PasswordAndFieldEncryptionTests extends ConsoleTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("FR-44 相同姓名密文不同，同时可以返回明文")
  protected void FR44_encryptedStorageAndPlainResponse() throws Exception {
    long twin = create(USERS_URL, Map.of("username", "twin", "displayName", "员工", "password", PASSWORD));
    String query = "select display_name from sys_user where id=?";
    String stored = db.queryForObject(query, String.class, user);
    assertNotEquals("员工", stored);
    assertNotEquals(stored, db.queryForObject(query, String.class, twin));
    assertTrue(result(call("GET", USERS_URL + "?keyword=worker", admin, null, 200)).toString().contains("员工"));
    assertTrue(db.queryForObject("select password_hash from sys_account where user_id=?", String.class, user).startsWith("$2"));
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", "bad-password"), 401);
    db.update("update sys_user set display_name='invalid' where id=?", user);
    call("GET", MY_PERMISSIONS_URL, employee, null, 401);
  }

  /** 电话来自员工同步，可以为空：空值不加密、库中仍为空；填写后同样随机加密，接口返回明文。 */
  @Test
  @Tag("边界值")
  @DisplayName("FR-44 电话为空时库中仍为空、接口返回空；填写后库中为密文，接口返回明文")
  protected void FR44_emptyPhoneStaysEmptyAndFilledPhoneIsEncrypted() throws Exception {
    String query = "select phone from sys_user where id=?";
    var row = users.findById(user).orElseThrow();
    row.setPhone(null);
    users.saveAndFlush(row);
    assertNull(db.queryForObject(query, String.class, user));
    assertTrue(result(call("GET", USERS_URL + "/" + user, admin, null, 200)).path("phone").isNull());
    row.setPhone("13800000001");
    users.saveAndFlush(row);
    String stored = db.queryForObject(query, String.class, user);
    assertTrue(stored.startsWith("v1:"), stored);
    assertFalse(stored.contains("13800000001"));
    assertEquals(
        "13800000001",
        result(call("GET", USERS_URL + "/" + user, admin, null, 200)).get("phone").asString());
  }

  /** 姓名在库内加密并对授权管理员正确回显。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-44 姓名在库内加密并对授权管理员正确回显")
  protected void FR44_protectsNameAndReadsItBack() throws Exception {
    String clearName = "普通测试员工";
    long id = create(USERS_URL, Map.of("username", "new-worker", "displayName", clearName, "password", PASSWORD));
    assertTrue(db.queryForObject("select display_name from sys_user where id=?", String.class, id).startsWith("v1:"));
    assertEquals(clearName, result(call("GET", USERS_URL + "/" + id, admin, null, 200)).get("displayName").asString());
  }

  /** 即使签名匹配，无法解密的人员密文也不能登录。 */
  @Test
  @Tag("异常")
  @DisplayName("FR-44 即使签名匹配，无法解密的人员密文也不能登录")
  protected void FR44_corruptCiphertextRejectedWithValidSignature() throws Exception {
    com.cdwy.permission.entity.user.UserAccount row = users.findById(user).orElseThrow();
    Object[] fields = row.signedFields();
    fields[4] = com.cdwy.permission.infrastructure.integrity.EncryptedText.BROKEN;
    com.cdwy.permission.infrastructure.integrity.Protection protection = context.getBean(com.cdwy.permission.infrastructure.integrity.Protection.class);
    db.update("update sys_user set display_name=?, signature=? where id=?", "v1:broken", protection.sign(fields), user);
    context.getBean(jakarta.persistence.EntityManager.class).clear();
    call("POST", LOGIN_URL, null, Map.of("username", "worker", "password", PASSWORD), 401);
  }

}
