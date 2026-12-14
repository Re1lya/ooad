package com.cdwy.permission.repository.rbac;

import com.cdwy.permission.entity.rbac.DutyRule;
import org.springframework.data.jpa.repository.JpaRepository;

/** 职责规则持久化。 */
public interface DutyRepository extends JpaRepository<DutyRule, Long> {}
