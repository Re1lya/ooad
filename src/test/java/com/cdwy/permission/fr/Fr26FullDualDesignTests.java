package com.cdwy.permission.fr;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cdwy.permission.support.*;
import org.junit.jupiter.api.*;

/** FR-26 全业务双设计 的结构化路线验收测试（等价类、边界值与异常）。 */
public class Fr26FullDualDesignTests extends ConsoleTestSupport {
  /** FR-26：两种配置均对外报告真实装载模式，防止部分服务静默回退。 */
  @Test
  @Tag("等价类")
  @DisplayName("FR-26 NFR-06 两种配置下全部业务模块都报告实际装载的设计路线")
  protected void FR26_allBusinessModulesReportSelectedStrategy() throws Exception {
    String selected = environment.getProperty("app.backend-strategy", "structured");
    for (String module :
        java.util.List.of(
            "users",
            "departments",
            "systems",
            "roles",
            "permissions",
            "resources",
            "authorization",
            "hierarchy",
            "authentication",
            "directorySync",
            "identity",
            "duties")) {
      mvc.perform(get(SYSTEM_INFO_URL).header("Authorization", "Bearer " + admin))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.modules." + module).value(selected));
    }
  }

}
