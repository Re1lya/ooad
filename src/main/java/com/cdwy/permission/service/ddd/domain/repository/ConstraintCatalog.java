package com.cdwy.permission.service.ddd.domain.repository;

import com.cdwy.permission.service.ddd.domain.model.ConstraintRule;
import java.util.*;

/** 职责约束仓储端口：读取、保存和删除 {@link ConstraintRule}；领域层不接触 JPA 实体。 */
public interface ConstraintCatalog {
  /** 全部规则（含已停用），按标识升序，成员按录入顺序。 */
  List<ConstraintRule> all();

  /** 按标识读取；不存在时返回空 Optional，由应用服务抛 {@code RULE_NOT_FOUND}。 */
  Optional<ConstraintRule> find(Long id);

  /**
   * 标识为空时连同成员按录入顺序新增，调用方须先确认成员存在；否则只写回启停状态。立即写入，返回带数据库标识的新对象。
   */
  ConstraintRule save(ConstraintRule value);

  /** 按标识删除规则及其成员，不存在时静默忽略。 */
  void delete(Long id);
}
