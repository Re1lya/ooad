package com.cdwy.permission.controller.rbac;

import com.cdwy.permission.dto.rbac.DutyRuleCreateDTO;
import com.cdwy.permission.service.port.rbac.DutyUseCase;
import com.cdwy.permission.service.port.rbac.IntegrityUseCase;
import com.cdwy.permission.vo.rbac.DutyRuleVO;
import com.cdwy.permission.vo.rbac.IntegrityAlertVO;
import org.springframework.stereotype.Component;

/** 职责约束与完整性维护的 DTO → 命令、结果 → VO 映射。 */
@Component
public class DutyVoMapper {
  /** 新建规则请求转为命令。 */
  public DutyUseCase.Input toCommand(DutyRuleCreateDTO dto) {
    return new DutyUseCase.Input(dto.kind(), dto.scope(), dto.maximum(), dto.members());
  }

  /** 规则结果转为 VO。 */
  public DutyRuleVO toVO(DutyUseCase.View view) {
    return new DutyRuleVO(
        view.id(), view.kind(), view.scope(), view.maximum(), view.members(), view.enabled());
  }

  /** 完整性异常转为 VO。 */
  public IntegrityAlertVO toVO(IntegrityUseCase.Alert alert) {
    return new IntegrityAlertVO(alert.table(), alert.id());
  }
}
