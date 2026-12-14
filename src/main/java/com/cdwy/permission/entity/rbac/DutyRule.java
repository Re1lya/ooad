package com.cdwy.permission.entity.rbac;

import jakarta.persistence.*;
import java.util.*;
import lombok.*;

/** 一条可独立启停的职责约束，先决规则按录入顺序存储 A、B。 */
@Entity
@Table(name = "sys_rbac_constraint")
@Getter
@Setter
public class DutyRule {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;
  @Column(nullable = false, length = 32)
  private String kind;
  @Column(nullable = false, length = 32)
  private String scope;
  private Integer maximum;
  private boolean enabled = true;
  @OneToMany(mappedBy = "rule", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("id ASC")
  private List<DutyMember> members = new ArrayList<>();
}
