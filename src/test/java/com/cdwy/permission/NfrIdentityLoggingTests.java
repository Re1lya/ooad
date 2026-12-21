package com.cdwy.permission;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.support.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.system.CapturedOutput;

/** NFR-11 接入应用菜单切换分层日志与密码不入日志测试（结构化路线）。 */
public class NfrIdentityLoggingTests extends IdentityTestSupport {
  @Test
  @Tag("等价类")
  @DisplayName("NFR-11 前端菜单切换携带 X-Client-Menu，后端 logback 日志按菜单记录请求与各层调用")
  protected void NFR11_menuSwitchProducesLayeredLogs(CapturedOutput output) throws Exception {
    mvc.perform(
            get(SYSTEMS_URL)
                .header("Authorization", "Bearer " + admin)
                .header("X-Client-Menu", "systems"))
        .andExpect(status().isOk())
        .andExpect(header().exists("X-Request-Id"));
    String log = output.getOut();
    assertTrue(log.contains("[menu=systems]"), "日志应包含菜单上下文");
    assertTrue(log.contains("请求开始 GET /api/systems 菜单=systems"));
    assertTrue(log.contains("[Controller] list() 完成"));
    assertTrue(log.contains("list() 完成") && log.contains("[" + layer() + "]"));
    assertTrue(log.contains("请求结束 GET /api/systems 状态=200"));
  }
  @Test
  @Tag("等价类")
  @DisplayName("NFR-11 登录请求体中的密码不进入任何日志")
  protected void NFR11_loginPasswordIsNeverLogged(CapturedOutput output) throws Exception {
    appLogin("SG000001", List.of(CPM));
    assertFalse(output.getOut().contains(PASSWORD));
  }
}
