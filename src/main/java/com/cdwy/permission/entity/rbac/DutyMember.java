package com.cdwy.permission.entity.rbac;

import com.cdwy.permission.entity.role.Role;
import com.cdwy.permission.entity.permission.Permission;
import jakarta.persistence.*;
import lombok.*;

/** 使用真实外键引用受约束的角色或权限。 */
@Entity
@Table(name = "sys_rbac_member")
@Getter
@Setter
public class DutyMember {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;
  @ManyToOne(optional = false)
  @JoinColumn(name = "constraint_id")
  private DutyRule rule;
  @ManyToOne
  @JoinColumn(name = "role_id")
  private Role role;
  @ManyToOne
  @JoinColumn(name = "permission_id")
  private Permission permission;

  public Long target() {
    return role == null ? permission.getId() : role.getId();
  }
}
