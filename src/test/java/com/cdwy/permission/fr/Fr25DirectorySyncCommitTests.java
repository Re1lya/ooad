package com.cdwy.permission.fr;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.config.*;
import com.cdwy.permission.controller.common.ApiExceptionHandler;
import com.cdwy.permission.entity.role.Role;
import com.cdwy.permission.infrastructure.integrity.Protection;
import com.cdwy.permission.repository.rbac.*;
import com.cdwy.permission.service.auth.ConsoleCatalog;
import com.cdwy.permission.service.port.data.DirectoryData;
import com.cdwy.permission.support.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import tools.jackson.databind.JsonNode;

/** FR-25 员工信息同步确认 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr25DirectorySyncCommitTests extends DirectorySyncTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-25 确认后建成“分公司 / 部门”两级树，同名部门分属不同分公司；新人员停用且无法登录；按分公司授予教师或学生")
  protected void FR25_commitBuildsTwoLevelTreeAndUnprovisionedUsers() throws Exception {
    JsonNode result = commit(workbook(ROWS), rule("teacher", "student"));
    assertTrue(result.get("applied").asBoolean());
    assertEquals(8, result.get("departmentsCreated").asInt());
    assertEquals(5, result.get("usersCreated").asInt());
    assertEquals(5, result.get("roleGrants").asInt());

    assertEquals(3, count("select count(*) from sys_department where parent_id is null"));
    assertEquals(
        3,
        count("select count(*) from sys_department where name = '综合办公室' and parent_id is not null"));
    assertEquals(0, count("select count(*) from sys_department where code is null"));
    assertEquals(
        "道路工程分公司",
        db.queryForObject(
            "select p.name from sys_user u join sys_account a on a.user_id = u.id"
                + " join sys_department d on d.id = u.department_id"
                + " join sys_department p on p.id = d.parent_id where a.username = 'SG000191'",
            String.class));
    assertEquals(
        0, count("select count(*) from sys_user where enabled = true and administrator = false"));
    login("SG000191", PASSWORD, 401);
    assertTrue(hasRole("SG000001", "teacher"));
    assertTrue(hasRole("SG000002", "teacher"));
    assertTrue(hasRole("SG000191", "student"));
    assertFalse(hasRole("SG000191", "teacher"));
    JsonNode user =
        result(call(get(url(USERS_SEARCH_URL, 1, 5, "SG000192")), 200)).get("items").get(0);
    assertEquals("吴承泽", user.get("displayName").asString());
    assertEquals("施工员", user.get("jobTitle").asString());
    assertEquals("道路工程分公司", user.get("companyName").asString());
    assertEquals("施工一部", user.get("sourceDepartment").asString());
    assertNotNull(user.get("departmentId"));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-25 重复执行同一份表没有任何变化")
  protected void FR25_rerunIsIdempotent() throws Exception {
    commit(workbook(ROWS), rule("teacher", "student"));
    JsonNode again = sync("preview", workbook(ROWS), rule("teacher", "student"), null, 200);
    assertEquals(0, again.get("departmentsCreated").asInt());
    assertEquals(8, again.get("departmentsKept").asInt());
    assertEquals(0, again.get("usersCreated").asInt());
    assertEquals(0, again.get("usersUpdated").asInt());
    assertEquals(5, again.get("usersUnchanged").asInt());
    assertEquals(0, again.get("roleGrants").asInt());
    commit(workbook(ROWS), rule("teacher", "student"));
    assertEquals(8, count("select count(*) from sys_department"));
    assertEquals(6, count("select count(*) from sys_account"));
    assertEquals(
        5,
        count(
            "select count(*) from sys_user_role ur join sys_role r on r.id = ur.role_id"
                + " where r.code in ('teacher', 'student')"));
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-25 变化的人员只更新姓名、部门、岗位与电话，保留密码、启用状态与已有角色；不在表中的人员不受影响；角色只增不减")
  protected void FR25_changesUpdateSourceFieldsAndKeepCredentialsAndGrants() throws Exception {
    commit(workbook(ROWS), rule("teacher", "student"));
    long id = userId("SG000191");
    call(put(url(USER_PASSWORD_URL, id)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password", PASSWORD))), 204);
    call(put(url(USER_STATUS_URL, id)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("enabled", true))), 200);
    login("SG000191", PASSWORD, 200);

    String[][] changed = {
      {"林思远", "SG000001", "道路工程分公司", "施工一部", "总工程师", "13800000001"},
      {"陈嘉禾", "SG000002", "总公司", "综合办公室", "主任", ""},
      {"周雨彤", "SG000191", "道路工程分公司", "施工一部", "职员", "13800000191"},
      {"吴承泽", "SG000192", "道路工程分公司", "施工一部", "施工员", "13800000192"}
    };
    JsonNode preview = sync("preview", workbook(changed), rule("teacher", "student"), null, 200);
    assertEquals(0, preview.get("departmentsCreated").asInt());
    assertEquals(2, preview.get("usersUpdated").asInt());
    assertEquals(2, preview.get("usersUnchanged").asInt());
    assertEquals(1, preview.get("roleGrants").asInt(), "林思远调到分公司，补授学生");
    commit(workbook(changed), rule("teacher", "student"));

    assertEquals("周雨彤", accounts.findByUsername("SG000191").orElseThrow().getDisplayName());
    assertEquals("13800000191", accounts.findByUsername("SG000191").orElseThrow().getPhone());
    assertEquals(0, result(call(get("/api/integrity"), 200)).size(), "员工同步及角色授予均应通过验签");
    String encryptedPhone = db.queryForObject("select phone from sys_user where id=?", String.class, userId("SG000191"));
    assertTrue(encryptedPhone.startsWith("v1:"));
    assertFalse(encryptedPhone.contains("13800000191"));
    assertEquals(
        "施工一部",
        db.queryForObject(
            "select d.name from sys_user u join sys_account a on a.user_id = u.id join"
                + " sys_department d on d.id = u.department_id where a.username = 'SG000191'",
            String.class));
    login("SG000191", PASSWORD, 200);
    assertTrue(hasRole("SG000001", "teacher"), "已有角色不撤销");
    assertTrue(hasRole("SG000001", "student"));
    assertEquals(1, count("select count(*) from sys_account where username = 'SG000300'"));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-25 确认时文件或规则与预览不一致须重新预览，且不写入")
  protected void FR25_digestMustMatchFileAndRule() throws Exception {
    byte[] file = workbook(ROWS);
    String digest =
        sync("preview", file, rule("teacher", "student"), null, 200).get("digest").asString();
    JsonNode stale = sync("commit", workbook(Arrays.copyOf(ROWS, 4)), rule("teacher", "student"), digest, 400);
    assertEquals("SYNC_PREVIEW_MISMATCH", stale.get("code").asString());
    assertTrue(stale.get("message").asString().contains("重新预览"));
    sync("commit", file, rule("teacher", null), digest, 400);
    sync("commit", file, Map.of("headOffice", "道路工程分公司", "headOfficeRole", "teacher", "branchRole", "student"), digest, 400);
    assertEquals(0, count("select count(*) from sys_department"));
    sync("commit", file, rule("teacher", "student"), digest, 200);
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-25 表中出现管理员账号时整批拒绝，已经建好的部门也回滚")
  protected void FR25_administratorConflictRollsBackEverything() throws Exception {
    String[][] rows = Arrays.copyOf(ROWS, ROWS.length + 1);
    rows[ROWS.length] = new String[] {"冒名", "sync-admin", "总公司", "综合办公室", "", ""};
    byte[] file = workbook(rows);
    JsonNode conflict = sync("preview", file, rule("teacher", "student"), null, 409);
    assertEquals("SYNC_ADMINISTRATOR_CONFLICT", conflict.get("code").asString());
    assertTrue(conflict.get("message").asString().contains("sync-admin"));
    Map<String, String> rule = rule("teacher", "student");
    String digest =
        DirectoryData.digest(
            new DirectoryData.Sheet(List.of(), sha256(file)),
            new DirectoryData.Rule(rule.get("headOffice"), rule.get("headOfficeRole"), rule.get("branchRole")));
    sync("commit", file, rule, digest, 409);
    assertEquals(0, count("select count(*) from sys_department"));
    assertEquals(1, count("select count(*) from sys_account"));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-25 只有一行、且各列都取到上限的员工表可以确认写入，再预览同一张表没有变化")
  protected void FR25_singleMaximumRowCommitsAndStaysIdempotent() throws Exception {
    JsonNode done = commit(workbook(new String[][] {MAX_ROW}), rule("teacher", "student"));
    assertEquals(1, done.get("usersCreated").asInt());
    JsonNode again = sync("preview", workbook(new String[][] {MAX_ROW}), rule("teacher", "student"), null, 200);
    assertEquals(0, again.get("usersCreated").asInt());
    assertEquals(0, again.get("usersUpdated").asInt());
    assertEquals(1, again.get("usersUnchanged").asInt());
  }

}
