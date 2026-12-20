package com.cdwy.permission.service.ddd.domain.model;

import java.util.HashSet;
import java.util.Objects;

/** 职责约束策略：每种规则类型各负责自身参数与授权不变量；没有对应策略的类型不能建立。 */
public interface AssignmentConstraint {
  /** 规则类型：LIMIT、SSD 或 REQUIRES。 */
  String kind();

  /** 新建规则时检查范围、上限与成员个数是否适合本类型。 */
  boolean accepts(ConstraintRule rule);

  /** 对事务内的授权快照检查不变量，不满足时抛出对应的冲突。 */
  void validate(ConstraintRule rule, ConstraintSet snapshot);

  /** 两条本类型的规则是否相同：范围、上限一致，成员不计顺序。上限有默认值或成员分先后的类型覆盖本方法。 */
  default boolean same(ConstraintRule a, ConstraintRule b) {
    return a.getScope().equals(b.getScope())
        && Objects.equals(a.getMaximum(), b.getMaximum())
        && new HashSet<>(a.getMembers()).equals(new HashSet<>(b.getMembers()));
  }
}
