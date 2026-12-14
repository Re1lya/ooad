import { hierarchyApi, permissionsApi, rolesApi } from '@/api';
import { ApiError } from '@/api/http';
import { canVisit } from '@/stores/session';
import type { PermissionView, ResourceView, RoleView, SystemView } from '@/api/types';

/** 并发分批读取，限制控制台对已有目录接口的并行请求数量。 */
async function inBatches<T, R>(items: T[], fn: (item: T) => Promise<R>): Promise<R[]> {
  const results: R[] = [];
  for (let start = 0; start < items.length; start += 8) {
    results.push(...await Promise.all(items.slice(start, start + 8).map(fn)));
  }
  return results;
}

/** 查询权限已有的显式接口绑定，供两个视图交叉核对。 */
export async function readPermissionBindings(permissions: PermissionView[]): Promise<Record<number, ResourceView[]>> {
  return Object.fromEntries(await inBatches(permissions, async permission =>
    [permission.id, await permissionsApi.resources(permission.id)] as const));
}

/** 零管理权限的准入身份可由应用说明、约定身份码或上级继承者补足展示归属；不改变服务端授权。 */
export async function readRoleApps(roles: RoleView[], systems: SystemView[], onEffective?: (roleId: number, applications: number[]) => void): Promise<Record<number, number[]>> {
  const self = systems.find(system => system.code === 'rbac');
  const apps: Record<number, number[]> = Object.fromEntries(await inBatches(roles, async role => {
    const effective = await rolesApi.effective(role.id);
    onEffective?.(role.id, effective.map(entry => entry.permission.systemId));
    if (role.code === 'rbac-admin') return [role.id, self ? [self.id] : []] as const;
    const direct = await rolesApi.permissions(role.id);
    return [role.id, [...new Set([...direct, ...effective.map(entry => entry.permission)].map(permission => permission.systemId))]] as const;
  }));
  const admissionRoles = new Set(roles.filter(role => role.code !== 'rbac-admin' && !apps[role.id]?.length).map(role => role.id));
  for (const role of roles.filter(role => admissionRoles.has(role.id))) {
    const code = role.code.toLowerCase();
    const description = (role.description ?? '').toLowerCase();
    apps[role.id] = systems.filter(system => {
      const appCode = system.code.toLowerCase();
      const named = description.includes(system.name.toLowerCase()) || description.includes(appCode);
      const coded = code === appCode || code.startsWith(`${appCode}-`) || code.startsWith(`${appCode}.`) || code.startsWith(`${appCode}_`);
      const courseIdentity = appCode === 'course-project-management' &&
        (['teacher', 'student'].includes(code) || description.includes('课程系统'));
      return named || coded || courseIdentity;
    }).map(system => system.id);
  }
  // 仅读授权页的账号没有继承目录权限，直接使用已有身份提示，不发起预期会被拒绝的请求。
  if (admissionRoles.size && (canVisit('/hierarchy') || canVisit('/roles'))) {
    try {
      const edges = await hierarchyApi.edges();
      let changed = true;
      while (changed) {
        changed = false;
        for (const edge of edges) {
          if (!admissionRoles.has(edge.inheritedRoleId)) continue;
          const previous = apps[edge.inheritedRoleId] ?? [];
          const inferred = [...new Set([...previous, ...(apps[edge.seniorRoleId] ?? [])])];
          if (inferred.length !== previous.length) {
            apps[edge.inheritedRoleId] = inferred;
            changed = true;
          }
        }
      }
    } catch (error) {
      // 菜单授权在页面打开后被收回时，保留说明推导结果；其他故障仍由调用方呈现。
      if (!(error instanceof ApiError) || error.status !== 403) throw error;
    }
  }
  return apps;
}

/** 用应用名称衬托角色适用范围。 */
export function roleAppLabel(ids: number[], systems: SystemView[]): string {
  if (ids.length > 1) return '跨应用';
  return systems.find(system => system.id === ids[0])?.name ?? '待分配权限';
}
