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

/** FR-24 员工信息同步预览 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr24DirectorySyncPreviewTests extends DirectorySyncTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("FR-24 预览只计算变化：两级部门、新人员、按分公司补授角色，不写数据库")
  protected void FR24_previewCountsChangesAndWritesNothing() throws Exception {
    JsonNode summary = sync("preview", workbook(ROWS), rule("teacher", "student"), null, 200);
    assertEquals(
        Set.of(
            "rows",
            "companies",
            "departmentsCreated",
            "departmentsKept",
            "usersCreated",
            "usersUpdated",
            "usersUnchanged",
            "roleGrants",
            "digest",
            "applied"),
        fields(summary));
    assertEquals(5, summary.get("rows").asInt());
    assertEquals(3, summary.get("companies").asInt());
    assertEquals(8, summary.get("departmentsCreated").asInt(), "3 个分公司 + 5 个部门");
    assertEquals(0, summary.get("departmentsKept").asInt());
    assertEquals(5, summary.get("usersCreated").asInt());
    assertEquals(5, summary.get("roleGrants").asInt());
    assertFalse(summary.get("applied").asBoolean());
    assertTrue(summary.get("digest").asString().matches("[0-9a-f]{64}"));
    assertEquals(0, count("select count(*) from sys_department"));
    assertEquals(1, count("select count(*) from sys_account"));
  }

  @Test
  @Tag("边界值")
  @DisplayName("FR-24 各列长度上限：姓名、分公司、部门、岗位 128 个字符，用户名 64 个字符，电话 32 个字符可以，各超出一位拒绝并指出行号")
  protected void FR24_columnLengthBoundaries() throws Exception {
    JsonNode preview = sync("preview", workbook(new String[][] {MAX_ROW}), rule(null, null), null, 200);
    assertEquals(1, preview.get("usersCreated").asInt());
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 0)}).contains("第 2 行：姓名超过 128 个字符"));
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 1)}).contains("第 2 行：用户名超过 64 个字符"));
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 2)}).contains("第 2 行：分公司超过 128 个字符"));
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 3)}).contains("第 2 行：部门超过 128 个字符"));
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 4)}).contains("第 2 行：岗位超过 128 个字符"));
    assertTrue(message(new String[][] {HEADER, longer(MAX_ROW, 5)}).contains("第 2 行：电话号码超过 32 个字符"));
  }

  @Test
  @Tag("异常")
  @DisplayName("FR-24 员工表格式错误逐项拒绝，并指出 Excel 行号")
  protected void FR24_invalidSheetsAreRejectedWithRowNumbers() throws Exception {
    assertTrue(message(new String[][] {{"姓名", "工号", "分公司", "部门", "岗位", "电话号码"}, ROWS[0]}).contains("表头"));
    assertTrue(message(new String[][] {HEADER}).contains("没有数据行"));
    assertTrue(message(new String[][] {HEADER, ROWS[0], ROWS[0]}).contains("第 3 行"));
    assertTrue(message(new String[][] {HEADER, {"甲", "SG 01", "总公司", "部门", "", ""}}).contains("第 2 行"));
    assertTrue(message(new String[][] {HEADER, {"甲", "SG0001", "", "部门", "", ""}}).contains("第 2 行：分公司不能为空"));
    assertTrue(message(new String[][] {HEADER, {"甲", "SG0001", "总公司", "部门", "", "1".repeat(33)}}).contains("电话号码超过 32 个字符"));
    JsonNode notExcel =
        sync("preview", "不是 Excel".getBytes(StandardCharsets.UTF_8), rule(null, null), null, 400);
    assertEquals("EXCEL_INVALID", notExcel.get("code").asString());
    assertTrue(notExcel.get("message").asString().contains("Excel"));
    assertEquals("BAD_REQUEST", sync("preview", new byte[0], rule(null, null), null, 400).get("code").asString());
    JsonNode noSheet = sync("preview", zipWith("readme.txt", "不是工作表"), rule(null, null), null, 400);
    assertEquals("EXCEL_INVALID", noSheet.get("code").asString());
    assertTrue(noSheet.get("message").asString().contains("缺少第一张工作表"), "具体原因不能被笼统提示替换");
    JsonNode unknownRole = sync("preview", workbook(ROWS), rule("nobody", null), null, 400);
    assertEquals("SYNC_ROLE_NOT_FOUND", unknownRole.get("code").asString());
    assertTrue(unknownRole.get("message").asString().contains("角色不存在"));
    assertEquals(
        "BAD_REQUEST",
        sync("preview", workbook(ROWS), Map.of("headOffice", " "), null, 400).get("code").asString());
  }

  @Test
  @Tag("等价类")
  @DisplayName("FR-24 按工作簿关系定位首张工作表并读取共享字符串（与课程系统提供的原表结构相同）")
  protected void FR24_firstWorksheetFollowsWorkbookRelationshipAndSharedStrings() throws Exception {
    JsonNode summary = sync("preview", sharedStringWorkbook(ROWS), rule("teacher", "student"), null, 200);
    assertEquals(5, summary.get("rows").asInt());
    assertEquals(5, summary.get("usersCreated").asInt());
  }

}
