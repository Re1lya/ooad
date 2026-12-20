package com.cdwy.permission.config;

import com.cdwy.permission.service.ddd.domain.model.*;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** DDD 路线的职责约束装配：领域策略不带 Spring 注解，在这里组成领域服务交给应用服务使用。 */
@Configuration
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DutyConstraintConfig {
  /** 三种 RBAC2 规则：直接授权上限、静态职责分离、先决条件。 */
  @Bean
  ConstraintPolicy constraintPolicy() {
    return new ConstraintPolicy(List.of(new Cardinality(), new SeparationOfDuty(), new Prerequisite()));
  }
}
