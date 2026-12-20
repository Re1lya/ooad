package com.cdwy.permission.service.ddd.domain.model;

import com.cdwy.permission.service.port.error.ConflictException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 职责约束领域服务：按类型选择策略，新建规则时检查参数，授权变更后对快照执行全部启用的规则。由配置层创建为单例，不能声明为 final（服务层切面要代理它）。 */
public class ConstraintPolicy {
  private final Map<String, AssignmentConstraint> strategies;

  /** 每种类型一个策略。 */
  public ConstraintPolicy(List<AssignmentConstraint> strategies) {
    this.strategies =
        strategies.stream().collect(Collectors.toMap(AssignmentConstraint::kind, Function.identity()));
  }

  /** 新建规则；类型未知或参数不合法抛 {@code INVALID_RULE}。 */
  public ConstraintRule define(String kind, String scope, Integer maximum, List<Long> members) {
    return ConstraintRule.define(kind, scope, maximum, members, strategies.get(kind));
  }

  /** 已有规则（含停用的）中有同类型且由该类型策略判定相同的规则时抛 {@code RULE_EXISTS}。 */
  public void requireNew(ConstraintRule rule, List<ConstraintRule> existing) {
    AssignmentConstraint strategy = strategies.get(rule.getKind());
    if (existing.stream().anyMatch(other -> other.getKind().equals(rule.getKind()) && strategy.same(rule, other)))
      throw new ConflictException("RULE_EXISTS", "已有相同的约束规则");
  }

  /** 任一启用的规则不满足即抛出对应冲突，由调用方事务整体回滚。 */
  public void enforce(List<ConstraintRule> rules, ConstraintSet snapshot) {
    for (ConstraintRule rule : rules)
      if (rule.getEnabled()) strategies.get(rule.getKind()).validate(rule, snapshot);
  }
}
