<template>
  <div>
    <PageHead title="工作台" subtitle="每个登录用户都有：本人的账号与权限概况；有管理菜单时同时显示对应的全局统计。" seal="览" />

    <section class="panel mine-summary" aria-label="我的概况">
      <div class="panel__head">
        <strong class="panel__title">我的概况</strong>
        <router-link to="/mine" class="btn btn--ghost btn--sm">个人中心 →</router-link>
      </div>
      <div class="panel__body">
        <p class="row" style="gap: 8px"><b>{{ me?.displayName }}</b><span class="mono faint">{{ me?.username }}</span><span v-if="me?.personType" class="chip">{{ personTypeText(me.personType) }}</span></p>
        <p class="muted small">有效权限 {{ origins.length }} 项，涉及 {{ appCount }} 个应用；可进入 {{ session.state.paths.size }} 个管理页面。</p>
        <p v-if="info" class="muted small">运行模式：{{ strategyText(info.backendStrategy) }} · {{ info.authorizationModel }}</p>
      </div>
    </section>

    <!-- 全局统计：按本人的管理菜单显示 -->
    <div v-if="stats.length" class="stats">
      <div v-for="s in stats" :key="s.label" class="stat panel">
        <div class="stat__num t-title">{{ s.value }}</div>
        <div class="stat__label">{{ s.label }}</div>
      </div>
    </div>

    <div v-if="checks.length" class="overview-grid">
      <section class="panel governance-summary">
        <div class="panel__head"><strong class="panel__title">纳管状态</strong><span v-if="canVisit('/systems')" class="chip status-ok">{{ systems.filter(app => app.enabled).length }} 个启用应用</span></div>
        <div class="panel__body health-list">
          <div v-for="item in checks" :key="item.name" class="health-row">
            <div class="row row--between"><b>{{ item.name }}</b><span class="mono">{{ item.active }} / {{ item.total }}</span></div>
            <progress :value="item.active" :max="Math.max(1, item.total)" :aria-label="item.name" />
          </div>
        </div>
      </section>
      <!-- 接入应用 -->
      <section v-if="canVisit('/systems')" class="panel">
        <div class="panel__head">
          <span class="panel__title">接入应用</span>
          <router-link v-if="canVisit('/systems')" to="/systems" class="btn btn--ghost btn--sm">管理 →</router-link>
        </div>
        <div class="panel__body" style="padding-top: 8px">
          <EmptyState v-if="!systems.length" glyph="未" text="还没有接入应用" hint="到「接入应用」页登记第一个系统" />
          <div v-for="sys in systems" :key="sys.id" class="sys-row">
            <span class="stamp" :class="sys.enabled ? 'stamp--on' : ''">{{ sys.enabled ? '已启用' : '停用' }}</span>
            <span class="grow">
              <b>{{ sys.name }}</b>
              <TechnicalCodes :values="[sys.code]" />
            </span>
            <span v-if="sys.baseUrl" class="mono faint small ellipsis" style="max-width: 200px">{{ sys.baseUrl }}</span>
          </div>
        </div>
      </section>
    </div>
    <section v-if="coverage.length" class="panel coverage">
      <div class="panel__head"><strong class="panel__title">应用权限覆盖</strong></div>
      <table class="ledger">
        <thead><tr><th>应用</th><th>菜单与按钮</th><th>已绑定 API</th><th>API 绑定覆盖率</th></tr></thead>
        <tbody><tr v-for="item in coverage" :key="item.id">
          <td>{{ item.name }}</td><td class="num">{{ item.permissions }}</td>
          <td class="num">{{ item.bound }} / {{ item.resources }}</td>
          <td><span class="chip" :class="item.bound === item.resources && item.resources ? 'status-ok' : 'status-warn'">{{ item.resources ? `${Math.round(item.bound / item.resources * 100)}%` : '暂无接口' }}</span></td>
        </tr></tbody>
      </table>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { meApi, permissionsApi, resourcesApi, rolesApi, systemsApi, usersApi } from '@/api';
import type { PermissionOrigin, RoleView, SystemView } from '@/api/types';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import PageHead from '@/components/PageHead.vue';
import EmptyState from '@/components/EmptyState.vue';
import { canVisit, session } from '@/stores/session';
import { readPermissionBindings } from '@/utils/applicationScope';
import { toast } from '@/stores/toast';
import { personTypeText, strategyText } from '@/utils/labels';

const systems = ref<SystemView[]>([]);
const roles = ref<RoleView[]>([]);
const userTotal = ref(0);
const coverage = ref<{ id: number; name: string; permissions: number; resources: number; bound: number }[]>([]);
const me = computed(() => session.state.user);
const origins = ref<PermissionOrigin[]>([]);
const appCount = computed(() => new Set(origins.value.map(o => o.permission.systemId)).size);
/** 全局统计只取本人能进入的管理页面所用的数据，没有对应菜单的不请求、不显示。 */
const checks = computed(() => [
  ...(canVisit('/systems') ? [{ name: '应用启用', active: systems.value.filter(app => app.enabled).length, total: systems.value.length }] : []),
  ...(canVisit('/roles') ? [{ name: '角色启用', active: roles.value.filter(role => role.enabled).length, total: roles.value.length }] : []),
]);
const info = computed(() => session.state.info);

const stats = computed(() => [
  ...(canVisit('/users') ? [{ label: '用户总数', value: userTotal.value }] : []),
  ...(canVisit('/roles')
    ? [{ label: '角色', value: roles.value.length }, { label: '启用角色', value: roles.value.filter((r) => r.enabled).length }]
    : []),
  ...(canVisit('/systems') ? [{ label: '接入应用', value: systems.value.length }] : []),
]);

onMounted(async () => {
  const [mine, sys, rol, usr] = await Promise.allSettled([
    meApi.origins(),
    canVisit('/systems') ? systemsApi.list() : Promise.resolve([]),
    canVisit('/roles') ? rolesApi.list() : Promise.resolve([]),
    canVisit('/users') ? usersApi.page(1, 1, '') : Promise.resolve(null),
  ]);
  if (mine.status === 'fulfilled') origins.value = mine.value;
  if (sys.status === 'fulfilled') systems.value = sys.value;
  if (rol.status === 'fulfilled') roles.value = rol.value;
  if (usr.status === 'fulfilled' && usr.value) userTotal.value = usr.value.total;
  if (!session.state.info) void session.loadInfo();
  if (!canVisit('/systems') || (!canVisit('/permissions') && !canVisit('/resources'))) return;
  try {
    const [permissions, resources] = await Promise.all([permissionsApi.list(), resourcesApi.list()]);
    const bindings = await readPermissionBindings(permissions);
    const boundIds = new Set(Object.values(bindings).flat().map(api => api.id));
    coverage.value = systems.value.map(app => {
      const apis = resources.filter(api => api.systemId === app.id);
      return { id: app.id, name: app.name, permissions: permissions.filter(permission => permission.systemId === app.id).length,
        resources: apis.length, bound: apis.filter(api => boundIds.has(api.id)).length };
    });
  } catch (error) {
    toast.fail(error);
  }
});
</script>

<style scoped>
.stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.stat {
  padding: 16px 18px 12px;
  border-top: 3px solid var(--ink);
}

.stat__num {
  font-size: 34px;
  line-height: 1.1;
}

.stat__label {
  font-size: 12.5px;
  color: var(--ink-soft);
  margin-top: 2px;
}

.overview-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 380px), 1fr));
  gap: 16px;
  align-items: start;
}

.modules {
  display: flex;
  flex-direction: column;
}

.module {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 0;
  border-bottom: 1px solid var(--line);
  font-size: 13px;
}

.module:last-child {
  border-bottom: 0;
}

.sys-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 0;
  border-bottom: 1px solid var(--line);
}

.sys-row:last-child {
  border-bottom: 0;
}
.coverage { margin-top: 16px; }
.health-list { display: grid; gap: 20px; }
.health-row progress { width: 100%; height: 10px; accent-color: #0f766e; }
.stat { border-top-color: #0f766e; }
</style>
