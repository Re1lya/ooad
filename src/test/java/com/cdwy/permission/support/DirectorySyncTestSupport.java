package com.cdwy.permission.support;

import static com.cdwy.permission.support.TestUrls.url;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.service.auth.AdminBootstrapService;
import com.cdwy.permission.service.port.data.DirectoryData;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-24、FR-25 员工信息同步集成测试基类：提供合成 XLSX 构造、摘要计算与同步请求辅助方法。
 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=first-review-integration-signing-secret-32-bytes",
      "permission.policy.external-max-days=7",
      "permission.policy.temporary-max-days=3",
      "permission.cors.allowed-origins=http://course.example, http://127.0.0.1:5173"
    })
@AutoConfigureMockMvc
public abstract class DirectorySyncTestSupport {
  protected static final String LOGIN_URL = "/api/auth/login";
  protected static final String ROLES_URL = "/api/roles";
  protected static final String ROLE_PERMISSION_URL =
      "/api/roles/{roleId}/permissions/{permissionId}";
  protected static final String SYNC_PREVIEW_URL = "/api/directory/sync/preview";
  protected static final String SYNC_STEP_URL = "/api/directory/sync/{step}";
  protected static final String USERS_SEARCH_URL =
      "/api/users?page={page}&pageSize={pageSize}&keyword={keyword}";
  protected static final String USERS_URL = "/api/users";
  protected static final String USER_PASSWORD_URL = "/api/users/{userId}/password";
  protected static final String USER_ROLE_URL = "/api/users/{userId}/roles/{roleId}";
  protected static final String USER_STATUS_URL = "/api/users/{userId}/status";
  protected static final String PASSWORD = "Fixture-2026!";
  public static final String[] HEADER = {"姓名", "用户名", "分公司", "部门", "岗位", "电话号码"};
  public static final String[][] ROWS = {
    {"林思远", "SG000001", "总公司", "工程管理部", "总工程师", "13800000001"},
    {"陈嘉禾", "SG000002", "总公司", "综合办公室", "主任", ""},
    {"周雨桐", "SG000191", "道路工程分公司", "综合办公室", "职员", "13800000191"},
    {"吴承泽", "SG000192", "道路工程分公司", "施工一部", "施工员", "13800000192"},
    {"郑书瑶", "SG000300", "桥梁工程分公司", "综合办公室", "职员", "13800000300"}
  };
  @Autowired
  protected MockMvc mvc;
  @Autowired
  protected JsonMapper json;
  @Autowired
  protected JdbcTemplate db;
  @Autowired
  protected com.cdwy.permission.repository.user.UserAccountRepository accounts;
  @Autowired
  protected AdminBootstrapService bootstrap;
  protected String admin;
  /** 各列都取到长度上限的一行：姓名、分公司、部门、岗位 128 个字符，用户名 64 个字符，电话 32 个字符。 */
  protected static final String[] MAX_ROW = {
    "姓".repeat(128), "S".repeat(64), "分".repeat(128), "部".repeat(128), "岗".repeat(128), "1".repeat(32)
  };

  @BeforeEach
  protected void fixture() throws Exception {
    TestDatabase.clear(db);
    bootstrap.initialize("sync-admin", PASSWORD);
    admin = login("sync-admin", PASSWORD, 200);
    role("teacher", "教师");
    role("student", "学生");
  }
  /** 把一行的第 column 列加长一个字符。 */
  protected static String[] longer(String[] row, int column) {
    String[] copy = row.clone();
    copy[column] = copy[column] + (column == 1 ? "S" : column == 5 ? "1" : "长");
    return copy;
  }
  /** 只含一个普通文件的 ZIP：能解压，但没有任何工作表。 */
  protected static byte[] zipWith(String name, String content) throws Exception {
    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
    try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
      zip.putNextEntry(new java.util.zip.ZipEntry(name));
      zip.write(content.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    return bytes.toByteArray();
  }
  protected JsonNode commit(byte[] file, Map<String, String> rule) throws Exception {
    String digest = sync("preview", file, rule, null, 200).get("digest").asString();
    return sync("commit", file, rule, digest, 200);
  }
  protected JsonNode sync(String step, byte[] file, Map<String, String> rule, String digest, int status)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(url(SYNC_STEP_URL, step)).file(file(file));
    rule.forEach((k, v) -> request.param(k, v));
    if (digest != null) request.param("digest", digest);
    request.header("Authorization", "Bearer " + admin);
    return result(mvc.perform(request).andExpect(status().is(status)).andReturn());
  }
  /** 预览一张格式错误的员工表：断言业务码为 EMPLOYEE_SHEET_INVALID，返回提示消息。 */
  protected String message(String[][] table) throws Exception {
    JsonNode error = sync("preview", rawWorkbook(table), rule(null, null), null, 400);
    assertEquals("EMPLOYEE_SHEET_INVALID", error.get("code").asString());
    return error.get("message").asString();
  }
  protected static Map<String, String> rule(String headOfficeRole, String branchRole) {
    Map<String, String> rule = new LinkedHashMap<>();
    rule.put("headOffice", "总公司");
    if (headOfficeRole != null) rule.put("headOfficeRole", headOfficeRole);
    if (branchRole != null) rule.put("branchRole", branchRole);
    return rule;
  }
  public static MockMultipartFile file(byte[] bytes) {
    return new MockMultipartFile(
        "employees",
        "员工信息表.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        bytes);
  }
  protected long role(String code, String name) throws Exception {
    return result(
            call(
                post(ROLES_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("code", code, "name", name))),
                201))
        .get("id")
        .asLong();
  }
  protected boolean hasRole(String username, String role) {
    return count(
            "select count(*) from sys_user_role ur join sys_role r on r.id = ur.role_id join"
                + " sys_account a on a.user_id = ur.user_id where a.username = '"
                + username
                + "' and r.code = '"
                + role
                + "'")
        == 1;
  }
  protected long userId(String username) {
    return db.queryForObject("select user_id from sys_account where username = ?", Long.class, username);
  }
  protected long count(String sql) {
    return db.queryForObject(sql, Long.class);
  }
  protected MvcResult call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, int status) throws Exception {
    return mvc.perform(request.header("Authorization", "Bearer " + admin)).andExpect(status().is(status)).andReturn();
  }
  protected String login(String username, String password, int status) throws Exception {
    MvcResult result =
        mvc.perform(
                post(LOGIN_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("username", username, "password", password))))
            .andExpect(status().is(status))
            .andReturn();
    return status == 200 ? result(result).get("accessToken").asString() : null;
  }
  protected JsonNode result(MvcResult result) {
    byte[] body = result.getResponse().getContentAsByteArray();
    return body.length == 0 ? json.createObjectNode() : json.readTree(new String(body, StandardCharsets.UTF_8));
  }
  protected Set<String> fields(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.propertyNames().forEach(names::add);
    return names;
  }
  protected static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }
  /** 员工表：表头加数据行。 */
  public static byte[] workbook(String[][] rows) throws Exception {
    String[][] table = new String[rows.length + 1][];
    table[0] = HEADER;
    System.arraycopy(rows, 0, table, 1, rows.length);
    return rawWorkbook(table);
  }
  /** 最小合法 OOXML：内联字符串、固定 sheet1；表格原样写入（用于构造格式错误的表）。 */
  protected static byte[] rawWorkbook(String[][] table) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      StringBuilder xml =
          new StringBuilder(
              "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
      for (int i = 0; i < table.length; i++) {
        xml.append("<row r=\"").append(i + 1).append("\">");
        for (int j = 0; j < table[i].length; j++)
          xml.append("<c r=\"")
              .append((char) ('A' + j))
              .append(i + 1)
              .append("\" t=\"inlineStr\"><is><t>")
              .append(table[i][j])
              .append("</t></is></c>");
        xml.append("</row>");
      }
      xml.append("</sheetData></worksheet>");
      entry(zip, "xl/worksheets/sheet1.xml", xml.toString());
    }
    return bytes.toByteArray();
  }
  /** 与课程系统原表相同的结构：工作簿关系指向 sheet2.xml，文本放在共享字符串表中。 */
  protected static byte[] sharedStringWorkbook(String[][] rows) throws Exception {
    List<String> shared = new ArrayList<>();
    StringBuilder sheet =
        new StringBuilder(
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
    String[][] table = new String[rows.length + 1][];
    table[0] = HEADER;
    System.arraycopy(rows, 0, table, 1, rows.length);
    for (int i = 0; i < table.length; i++) {
      sheet.append("<row r=\"").append(i + 1).append("\">");
      for (int j = 0; j < table[i].length; j++) {
        if (table[i][j].isEmpty()) continue;
        shared.add(table[i][j]);
        sheet.append("<c r=\"").append((char) ('A' + j)).append(i + 1).append("\" t=\"s\"><v>").append(shared.size() - 1).append("</v></c>");
      }
      sheet.append("</row>");
    }
    sheet.append("</sheetData></worksheet>");
    StringBuilder strings = new StringBuilder("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
    shared.forEach(s -> strings.append("<si><t>").append(s).append("</t></si>"));
    strings.append("</sst>");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      entry(
          zip,
          "xl/workbook.xml",
          "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
              + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
              + "<sheets><sheet name=\"员工信息\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
      entry(
          zip,
          "xl/_rels/workbook.xml.rels",
          "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
              + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
              + " Target=\"worksheets/sheet2.xml\"/></Relationships>");
      entry(zip, "xl/worksheets/sheet2.xml", sheet.toString());
      entry(zip, "xl/sharedStrings.xml", strings.toString());
    }
    return bytes.toByteArray();
  }
  protected static void entry(ZipOutputStream zip, String path, String text) throws Exception {
    zip.putNextEntry(new ZipEntry(path));
    zip.write(text.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }
}
