package com.cdwy.permission;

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

/** NFR-08 一万行员工同步与数据库分页性能边界测试（结构化路线）。 */
public class NfrDirectoryVolumeTests extends DirectorySyncTestSupport {
  @Test
  @Tag("边界值")
  @DisplayName("NFR-08 一万行员工表（与课程系统员工表同规模）在一个事务内同步，部门与人员按数据库分页查询")
  protected void NFR08_tenThousandRows() throws Exception {
    String[] companies = {"总公司", "道路工程分公司", "桥梁工程分公司", "隧道工程分公司", "轨道交通分公司", "管网工程分公司", "水务工程分公司", "园林绿化分公司", "照明工程分公司", "市政养护分公司"};
    String[] departments = {"综合办公室", "财务部", "市场经营部", "工程技术部", "安全质量部", "物资设备部", "人力资源部", "第一项目部", "第二项目部", "第三项目部", "第四项目部"};
    String[][] rows = new String[10_000][];
    for (int i = 0; i < rows.length; i++) {
      String company = i < 190 ? companies[0] : companies[1 + (i - 190) % 9];
      rows[i] =
          new String[] {
            "员工" + i, String.format("SG%06d", i + 1), company, departments[i % departments.length], "职员", ""
          };
    }
    byte[] file = workbook(rows);
    long started = System.nanoTime();
    JsonNode result = commit(file, rule("teacher", "student"));
    long seconds = (System.nanoTime() - started) / 1_000_000_000;
    System.out.println("一万行员工信息同步耗时 " + seconds + " 秒");
    assertEquals(10_000, result.get("usersCreated").asInt());
    assertEquals(10 + 10 * 11, result.get("departmentsCreated").asInt());
    assertEquals(10_000, result.get("roleGrants").asInt());
    assertEquals(190, count("select count(*) from sys_user_role ur join sys_role r on r.id = ur.role_id where r.code = 'teacher'"));
    assertEquals(9_810, count("select count(*) from sys_user_role ur join sys_role r on r.id = ur.role_id where r.code = 'student'"));
    JsonNode again = sync("preview", file, rule("teacher", "student"), null, 200);
    assertEquals(10_000, again.get("usersUnchanged").asInt());
    assertEquals(0, again.get("roleGrants").asInt());
  }
}
