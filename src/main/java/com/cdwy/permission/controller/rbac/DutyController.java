package com.cdwy.permission.controller.rbac;

import com.cdwy.permission.config.BusinessAccess;
import com.cdwy.permission.config.CurrentUser;
import com.cdwy.permission.dto.common.StatusDTO;
import com.cdwy.permission.dto.rbac.DutyRuleCreateDTO;
import com.cdwy.permission.service.port.error.ForbiddenException;
import com.cdwy.permission.service.port.rbac.*;
import com.cdwy.permission.vo.rbac.DutyRuleVO;
import com.cdwy.permission.vo.rbac.IntegrityAlertVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 控制台职责约束与完整性维护入口。 */
@RestController
@BusinessAccess(BusinessAccess.CONSOLE)
@lombok.RequiredArgsConstructor
@RequestMapping("/api")
public class DutyController {
  private final DutyUseCase duties;
  private final IntegrityUseCase integrity;
  private final DutyVoMapper mapper;

  @GetMapping("/constraints")
  public List<DutyRuleVO> list() {
    return duties.list().stream().map(mapper::toVO).toList();
  }

  @PostMapping("/constraints")
  @ResponseStatus(HttpStatus.CREATED)
  public DutyRuleVO create(@RequestBody DutyRuleCreateDTO input) {
    return mapper.toVO(duties.create(mapper.toCommand(input)));
  }

  @PutMapping("/constraints/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void status(@PathVariable Long id, @Valid @RequestBody StatusDTO input) {
    duties.status(id, input.enabled());
  }

  @DeleteMapping("/constraints/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable Long id) {
    duties.delete(id);
  }

  @GetMapping("/integrity")
  public List<IntegrityAlertVO> alerts() {
    return integrity.alerts().stream().map(mapper::toVO).toList();
  }

  @PostMapping("/integrity/{table}/{id}/resign")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void resign(@PathVariable String table, @PathVariable Long id, HttpServletRequest request) {
    if (!CurrentUser.from(request).administrator()) throw new ForbiddenException("仅管理员可重签");
    integrity.resign(table, id);
  }
}
