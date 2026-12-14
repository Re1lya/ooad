<template>
  <div>
    <PageHead title="用户授权" subtitle="为用户分配角色，核对角色覆盖的应用。" seal="授" />

    <AppScope v-model="applicationId" :systems="systems" />
    <div class="grants-grid">
      <!-- 挑人 -->
      <div class="panel">
        <div class="panel__head">
          <input v-model.trim="keyword" class="input" placeholder="搜登录账号…" @keyup.enter="search" />
        </div>
        <div class="user-list">
          <button
            v-for="u in page.items"
            :key="u.id"
            class="user-item"
            :class="{ 'user-item--on': current?.id === u.id }"
            @click="pick(u)"
          >
            <span class="user-item__avatar">{{ u.displayName.slice(0, 1) }}</span>
            <span class="grow" style="text-align: left">
              <b>{{ u.displayName }}</b>
              <span class="faint small" style="margin-left: 6px">{{ u.username }}</span>
            </span>
            <span v-if="!u.enabled" class="stamp">停用</span>
          </button>
          <EmptyState v-if="!page.items.length" glyph="人" text="没有查到用户" />
        </div>
        <Pager :page="page.page" :page-size="page.pageSize" :total="page.total" @change="loadUsers" />
      </div>

      <!-- 盖印 -->
      <div class="panel">
        <div class="panel__head">
          <span class="panel__title">
            {{ current ? `「${current.displayName}」的角色` : '选择用户' }}
          </span>
          <span v-if="current" class="chip mono">{{ current.username }}</span>
        </div>
        <div class="panel__body">
          <template v-if="current">
            <div class="notice grant-summary row wrap">
              <span class="grow">已分配 {{ granted.length }} 个角色，涉及 {{ coveredApps.length }} 个应用 · {{ effectiveCount }} 项有效权限</span>
              <span v-if="!applicationId && coveredApps.length > 1" class="row wrap"><span v-for="app in coveredApps" :key="app" class="chip">{{ app }}</span></span>
              <router-link v-if="canVisit('/effective')" class="btn btn--sm" :to="`/effective?userId=${current.id}`">核对权限来源</router-link>
            </div>
            <p v-if="!writable" class="muted small">当前账号可查看授权。</p>
            <section v-for="group in roleGroups" :key="group.name" class="grant-group">
              <h3>{{ group.name }}</h3>
              <div class="role-grid">
                <button v-for="r in group.roles" :key="r.id" class="role-card"
                  :class="{ 'role-card--on': grantedIds.has(r.id) }" :aria-pressed="grantedIds.has(r.id)"
                  :disabled="busy || loadingGrants || !writable || (!r.enabled && !grantedIds.has(r.id))" @click="flip(r)">
                  <strong>{{ r.name }}</strong><span class="chip" :class="grantedIds.has(r.id) ? 'status-ok' : ''">{{ grantedIds.has(r.id) ? '已分配' : '未分配' }}</span>
                  <span v-if="!r.enabled" class="chip status-off">已停用</span><TechnicalCodes :values="[r.code]" />
                </button>
              </div>
            </section>
            <EmptyState v-if="!roleGroups.length" text="当前应用视角暂无可分配角色" />
          </template>
          <EmptyState v-else glyph="挑" text="选择一名用户" hint="查看已分配角色或更新授权。" />
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute } from 'vue-router';
import { rolesApi, systemsApi, usersApi } from '@/api';
import type { RoleView, SystemView, UserPage, UserView } from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import PageHead from '@/components/PageHead.vue';
import Pager from '@/components/Pager.vue';
import EmptyState from '@/components/EmptyState.vue';
import { toast } from '@/stores/toast';
import { readRoleApps, roleAppLabel } from '@/utils/applicationScope';
import { can, canVisit } from '@/stores/session';

const route = useRoute();
const page = ref<UserPage>({ page: 1, pageSize: 12, total: 0, items: [] });
const keyword = ref('');
const roles = ref<RoleView[]>([]);
const current = ref<UserView | null>(null);
const granted = ref<RoleView[]>([]);
const effectiveCount = ref(0);
const loadingGrants = ref(false);
let selectionVersion = 0;
const busy = ref(false);

const grantedIds = computed(() => new Set(granted.value.map((r) => r.id)));
/** 给人分配、取消角色的接口由“维护用户”按钮授权。 */
const writable = computed(() => can('rbac.users.write') || can('rbac.grants.write'));
const systems = ref<SystemView[]>([]);
const applicationId = ref(0);
const appsByRole = ref<Record<number, number[]>>({});
const coveredApps = computed(() => {
  const ids = new Set(granted.value.flatMap(role => appsByRole.value[role.id] ?? []));
  return systems.value.filter(system => ids.has(system.id)).map(system => system.name);
});
const roleGroups = computed(() => {
  const groups = new Map<string, RoleView[]>();
  for (const role of roles.value) {
    const ids = appsByRole.value[role.id] ?? [];
    if (applicationId.value && !ids.includes(applicationId.value)) continue;
    const label = roleAppLabel(ids, systems.value);
    const group = groups.get(label) ?? [];
    group.push(role);
    groups.set(label, group);
  }
  return [...groups].map(([name, roles]) => ({ name, roles }));
});

async function loadUsers(toPage = 1): Promise<void> {
  try {
    page.value = await usersApi.page(toPage, page.value.pageSize, keyword.value);
  } catch (e) {
    toast.fail(e);
  }
}

function search(): void {
  void loadUsers(1);
}

async function pick(u: UserView): Promise<void> {
  const version = ++selectionVersion;
  current.value = u;
  granted.value = [];
  effectiveCount.value = 0;
  loadingGrants.value = true;
  try {
    const [assigned, origins] = await Promise.all([usersApi.roles(u.id), usersApi.origins(u.id)]);
    if (version !== selectionVersion) return;
    granted.value = assigned;
    effectiveCount.value = origins.length;
  } catch (error) {
    if (version === selectionVersion) toast.fail(error);
  } finally {
    if (version === selectionVersion) loadingGrants.value = false;
  }
}

async function flip(r: RoleView): Promise<void> {
  const user = current.value;
  if (!user || busy.value || loadingGrants.value || !writable.value) return;
  busy.value = true;
  try {
    if (grantedIds.value.has(r.id)) {
      await usersApi.revokeRole(user.id, r.id);
      toast.ok(`已收回 ${user.displayName} 的「${r.name}」`);
    } else {
      await usersApi.grantRole(user.id, r.id);
      toast.ok(`已授予 ${user.displayName}「${r.name}」`);
    }
    if (current.value?.id === user.id) await pick(user);
  } catch (e) {
    toast.fail(e);
  } finally {
    busy.value = false;
  }
}

onMounted(async () => {
  void loadUsers(1);
  try {
    [roles.value, systems.value] = await Promise.all([rolesApi.list(), systemsApi.list()]);
    appsByRole.value = await readRoleApps(roles.value, systems.value);
  } catch (e) {
    toast.fail(e);
  }
  const preset = Number(route.query.userId);
  if (preset) {
    try {
      await pick(await usersApi.one(preset));
    } catch {
      /* 预填用户不存在就空着 */
    }
  }
});
</script>

<style scoped>
.grants-grid {
  display: grid;
  grid-template-columns: 340px 1fr;
  gap: 16px;
  align-items: start;
}

@media (max-width: 900px) {
  .grants-grid {
    grid-template-columns: 1fr;
  }
}

.grant-summary {
  border-left-color: #0f766e;
  background: #f0fdfa;
  color: #115e59;
}

@media (min-width: 901px) {
  .grants-grid > .panel:first-child {
    position: sticky;
    top: 16px;
  }
}

.user-list {
  max-height: 60vh;
  overflow-y: auto;
}

.user-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 9px 14px;
  border: 0;
  border-bottom: 1px solid var(--line);
  background: transparent;
  font-family: var(--font-body);
  font-size: 13.5px;
  color: var(--ink);
  cursor: pointer;
  transition: background 0.12s;
}

.user-item:hover {
  background: rgba(33, 29, 22, 0.03);
}

.user-item--on {
  background: var(--cinnabar-wash);
  box-shadow: inset 3px 0 0 var(--cinnabar);
}

.user-item__avatar {
  width: 26px;
  height: 26px;
  border-radius: 4px;
  background: var(--ink);
  color: var(--paper);
  font-family: var(--font-title);
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.role-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 12px;
}

 .role-card { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 12px; text-align: left; background: white; color: var(--ink); border: 1px solid var(--line); border-radius: 8px; cursor: pointer; }
.role-card strong { flex: 1; text-align: left; }
.role-card--on { border-color: #99f6e4; background: #f0fdfa; }
.role-card:disabled { cursor: default; }
.grant-group h3 { font-size: 14px; color: var(--ink-soft); }
</style>
