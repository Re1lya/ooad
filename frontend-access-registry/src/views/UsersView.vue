<template>
  <div>
    <PageHead title="用户" subtitle="管理人员资料、账号状态和角色分配。" seal="员">
      <template #actions>
        <input v-model.trim="keyword" class="input" style="width: 220px" placeholder="搜登录账号…" @keyup.enter="search" />
        <button class="btn" @click="reload(1)">搜索</button>
        <template v-if="writable">
          <button class="btn" :disabled="busy || !page.total" @click="toggleAll(true)">全部启用</button>
          <button class="btn" :disabled="busy || !page.total" @click="toggleAll(false)">全部停用</button>
          <button class="btn btn--seal" @click="openCreate">登记用户</button>
        </template>
      </template>
    </PageHead>

    <div class="panel">
      <table class="ledger">
        <thead>
          <tr>
            <th>账号</th>
            <th>姓名</th>
            <th>部门</th>
            <th>角色</th>
            <th>人员类型</th>
            <th>有效期至</th>
            <th>状态</th>
            <th style="width: 220px; text-align: right">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="u in page.items" :key="u.id">
            <td class="mono">
              <button class="user-link mono" title="查看详细信息" @click="openProfile(u, 'detail')">{{ u.username }}</button>
            </td>
            <td>
              <button class="user-link" title="查看详细信息" @click="openProfile(u, 'detail')">
                <b>{{ u.displayName }}</b>
              </button>
              <span v-if="u.administrator" class="chip" style="margin-left: 6px">系统保护</span>
              <span v-if="isSelf(u)" class="chip" style="margin-left: 6px">本人</span>
            </td>
            <td class="muted">{{ departmentLabel(u.departmentId) }}</td>
            <td><div class="row wrap"><span v-for="role in rolesByUser[u.id]" :key="role.id" class="chip">{{ role.name }}</span></div>
              <span v-if="!rolesByUser[u.id]?.length" class="muted small">{{ rolesByUser[u.id] ? '未分配' : '待加载' }}</span></td>
            <td class="muted small">{{ personTypeText(u.personType) }}</td>
            <td class="num muted">{{ u.expiresAt ? u.expiresAt.slice(0, 10) : '长期' }}</td>
            <td>
              <Toggle
                v-if="writable && !isSelf(u) && !u.administrator"
                :model-value="u.enabled"
                :disabled="busy"
                @change="(v) => toggle(u, v)"
              />
              <span v-else class="stamp" :class="u.enabled ? 'stamp--on' : ''">{{ u.enabled ? '启用' : '停用' }}</span>
            </td>
            <td style="text-align: right; white-space: nowrap">
              <template v-if="writable">
                <button class="btn btn--ghost btn--sm" @click="openEdit(u)">编辑</button>
                <button class="btn btn--ghost btn--sm" @click="openPassword(u)">重置密码</button>
              </template>
              <button v-if="canGrant" class="btn btn--ghost btn--sm" @click="openProfile(u, 'grants')">授权</button>
              <button v-if="canEffective" class="btn btn--ghost btn--sm" @click="openProfile(u, 'effective')">权限来源</button>
              <button v-if="writable && !isSelf(u) && !u.administrator" class="btn btn--danger-ghost btn--sm" @click="remove(u)">删除</button>
            </td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!loading && !page.items.length" glyph="无" text="没有查到用户" hint="换个关键词，或登记新用户" />
      <Pager :page="page.page" :page-size="page.pageSize" :total="page.total" @change="reload" />
    </div>

    <!-- 登记 / 编辑 -->
    <Modal :open="editor.open" :title="editor.id ? '修改资料' : '登记用户'" @close="editor.open = false">
      <div class="grid2">
        <div class="field">
          <label>账号 <b v-if="!editor.id">*</b></label>
          <input v-model.trim="editor.form.username" class="input mono" :disabled="!!editor.id" placeholder="工号或学号" />
        </div>
        <div class="field">
          <label>姓名 <b>*</b></label>
          <input v-model.trim="editor.form.displayName" class="input" placeholder="显示姓名" />
        </div>
        <div v-if="!editor.id" class="field">
          <label>初始密码 <b>*</b></label>
          <input v-model="editor.form.password" class="input" type="password" placeholder="符合密码策略" />
        </div>
        <div class="field">
          <label>人员类型</label>
          <select v-model="editor.form.personType" class="select" @change="onTypeChange">
            <option v-for="t in PERSON_TYPES" :key="t.value" :value="t.value">{{ t.label }}</option>
          </select>
        </div>
        <div class="field" :style="editor.id ? '' : 'grid-column: 1 / -1'">
          <label>所属部门</label>
          <select v-model="editor.form.departmentId" class="select">
            <option :value="null">暂不分配</option>
            <option v-for="d in deptOptions" :key="d.id" :value="d.id">{{ d.label }}</option>
          </select>
        </div>
        <div v-if="editor.form.personType !== 'EMPLOYEE'" class="field">
          <label>有效期至 <b>*</b></label>
          <input v-model="editor.form.expiresOn" class="input" type="date" :min="today" />
        </div>
      </div>
      <p class="notice notice--tip" style="margin: 4px 0 0">
        正式员工长期有效；外部、临时人员必须设有效期，到期后不能登录，最长天数以后端策略为准。
      </p>
      <template #foot>
        <button class="btn" @click="editor.open = false">取消</button>
        <button class="btn btn--seal" :disabled="busy || !canSave" @click="save">保存</button>
      </template>
    </Modal>

    <!-- 设密码 -->
    <Modal :open="pwd.open" :title="`为 ${pwd.name} 重设密码`" @close="pwd.open = false">
      <div class="field">
        <label>新密码 <b>*</b></label>
        <input v-model="pwd.password" class="input" type="password" placeholder="符合密码策略" />
      </div>
      <p class="notice notice--tip" style="margin: 0">重设后，此人已登录的会话随即失效，需要用新密码重新登录。</p>
      <template #foot>
        <button class="btn" @click="pwd.open = false">取消</button>
        <button class="btn btn--seal" :disabled="busy || !pwd.password" @click="savePassword">重置密码</button>
      </template>
    </Modal>

    <!-- 人员详情 / 用户授权 / 权限来源 -->
    <Modal
      :open="profile.open"
      :title="profile.user ? `${profile.user.displayName}（${profile.user.username}）` : '用户详情'"
      wide
      @close="profile.open = false"
    >
      <template v-if="profile.user">
        <div class="profile-tabs">
          <button
            class="btn btn--sm"
            :class="profile.tab === 'detail' ? 'btn--seal' : 'btn--ghost'"
            @click="profile.tab = 'detail'"
          >
            详细信息
          </button>
          <button
            v-if="canGrant"
            class="btn btn--sm"
            :class="profile.tab === 'grants' ? 'btn--seal' : 'btn--ghost'"
            @click="profile.tab = 'grants'"
          >
            用户授权
          </button>
          <button
            v-if="canEffective"
            class="btn btn--sm"
            :class="profile.tab === 'effective' ? 'btn--seal' : 'btn--ghost'"
            @click="profile.tab = 'effective'"
          >
            权限来源
          </button>
        </div>

        <!-- Tab 1: 详细信息 -->
        <div v-if="profile.tab === 'detail'" class="detail-body">
          <div class="detail-grid">
            <div class="detail-item">
              <span class="detail-item__label">账号</span>
              <span class="detail-item__value mono">{{ profile.user.username }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">姓名</span>
              <span class="detail-item__value">
                <b>{{ profile.user.displayName }}</b>
                <span v-if="profile.user.administrator" class="chip" style="margin-left: 6px">系统保护</span>
                <span v-if="isSelf(profile.user)" class="chip" style="margin-left: 6px">本人</span>
              </span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">账号状态</span>
              <span class="detail-item__value">
                <span class="stamp" :class="profile.user.enabled ? 'stamp--on' : ''">
                  {{ profile.user.enabled ? '启用' : '停用' }}
                </span>
              </span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">人员类型</span>
              <span class="detail-item__value">{{ personTypeText(profile.user.personType) }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">所属部门</span>
              <span class="detail-item__value">{{ departmentLabel(profile.user.departmentId) }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">分公司 / 单位</span>
              <span class="detail-item__value">{{ profile.user.companyName || '—' }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">来源部门</span>
              <span class="detail-item__value">{{ profile.user.sourceDepartment || '—' }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">岗位</span>
              <span class="detail-item__value">{{ profile.user.jobTitle || '—' }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">电话号码</span>
              <span class="detail-item__value mono">{{ profile.user.phone || '—' }}</span>
            </div>
            <div class="detail-item">
              <span class="detail-item__label">有效期至</span>
              <span class="detail-item__value num">{{ profile.user.expiresAt ? profile.user.expiresAt.slice(0, 10) : '长期' }}</span>
            </div>
            <div class="detail-item detail-item--full">
              <span class="detail-item__label">已分配角色</span>
              <div class="row wrap" style="margin-top: 4px">
                <span v-for="r in profile.granted" :key="r.id" class="chip">{{ r.name }}</span>
                <span v-if="!profile.loading && !profile.granted.length" class="muted small">暂未分配角色</span>
                <span v-if="profile.loading" class="muted small">加载中…</span>
              </div>
            </div>
          </div>
          <div v-if="writable" class="row" style="margin-top: 14px; gap: 8px">
            <button class="btn btn--sm" @click="openEditFromProfile">编辑资料</button>
            <button class="btn btn--sm" @click="openPasswordFromProfile">重置密码</button>
          </div>
        </div>

        <!-- Tab 2: 用户授权 -->
        <div v-else-if="profile.tab === 'grants'">
          <AppScope v-model="profile.applicationId" :systems="systems" />
          <div class="notice grant-summary row wrap" style="margin-top: 10px">
            <span class="grow">
              已分配 {{ profile.granted.length }} 个角色，涉及 {{ coveredApps.length }} 个应用 · {{ profile.origins.length }} 项有效权限
            </span>
            <span v-if="!profile.applicationId && coveredApps.length > 1" class="row wrap">
              <span v-for="app in coveredApps" :key="app" class="chip">{{ app }}</span>
            </span>
          </div>
          <p v-if="!grantWritable" class="muted small">当前账号仅可查看授权。</p>
          <section v-for="group in roleGroups" :key="group.name" class="grant-group">
            <h3>{{ group.name }}</h3>
            <div class="role-grid">
              <button
                v-for="r in group.roles"
                :key="r.id"
                class="role-card"
                :class="{
                  'role-card--on': draftIdSet.has(r.id),
                  'role-card--pending': draftIdSet.has(r.id) !== grantedIds.has(r.id),
                }"
                :aria-pressed="draftIdSet.has(r.id)"
                :disabled="profile.busy || profile.loading || !grantWritable || (!r.enabled && !grantedIds.has(r.id) && !draftIdSet.has(r.id))"
                @click="toggleDraftRole(r)"
              >
                <strong>{{ r.name }}</strong>
                <span class="chip" :class="draftIdSet.has(r.id) ? 'status-ok' : ''">
                  {{ roleBadgeText(r.id) }}
                </span>
                <span v-if="!r.enabled" class="chip status-off">已停用</span>
                <TechnicalCodes :values="[r.code]" />
              </button>
            </div>
          </section>
          <EmptyState v-if="!roleGroups.length" text="当前应用视角暂无可分配角色" />
          <div v-if="grantWritable" class="grant-actions row wrap">
            <span class="grow small muted">
              <template v-if="hasGrantChanges">
                待保存变更：授予 {{ pendingGrantIds.length }} 个，收回 {{ pendingRevokeIds.length }} 个
              </template>
              <template v-else>勾选角色后点击「确认授权」生效</template>
            </span>
            <button v-if="hasGrantChanges" class="btn btn--sm" :disabled="profile.busy" @click="resetDraftRoles">重置</button>
            <button
              class="btn btn--seal btn--sm"
              :disabled="profile.busy || profile.loading || !hasGrantChanges"
              @click="confirmGrants"
            >
              确认授权
            </button>
          </div>
        </div>

        <!-- Tab 3: 权限来源 -->
        <div v-else-if="profile.tab === 'effective'">
          <AppScope v-model="profile.applicationId" :systems="scopeSystems" />
          <div class="notice row wrap" style="margin-top: 10px">
            <span class="grow">当前共有 {{ visibleOrigins.length }} 项有效权限</span>
          </div>
          <EmptyState v-if="profile.loading" glyph="溯" text="正在加载权限来源…" />
          <EmptyState
            v-else-if="!visibleOrigins.length"
            glyph="无"
            text="此人暂无任何有效权限"
            hint="可在「用户授权」页签为其分配角色，或检查角色、权限与应用是否停用"
          />
          <div v-else class="trace-list">
            <div v-for="o in visibleOrigins" :key="o.permission.id" class="trace">
              <div class="trace__head">
                <span v-if="showTechnical" class="chip mono">{{ o.permission.code }}</span>
                <b>{{ o.permission.name }}</b>
                <span class="faint small">{{ o.permission.type === 'MENU' ? '菜单' : '按钮' }}</span>
                <span class="grow" />
                <span class="faint small">{{ systemName(o.permission.systemId) }}</span>
                <span class="stamp" :class="o.permission.active ? 'stamp--on' : ''">
                  {{ o.permission.active ? '有效' : '停用' }}
                </span>
              </div>
              <div class="trace__sources">
                <div v-for="(s, i) in o.sources" :key="i" class="trace__source">
                  <span class="stamp" :class="s.inherited ? 'stamp--hot' : 'stamp--on'">
                    {{ s.inherited ? '继承' : '直接' }}
                  </span>
                  <span class="small">
                    {{
                      s.inherited
                        ? `经角色「${s.assignedRoleName}」继承自「${s.permissionRoleName}」`
                        : `角色「${s.permissionRoleName}」直接持有`
                    }}
                  </span>
                  <span v-if="s.path.length > 1" class="trace__path">{{ pathText(s.path, roleNameMap) }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>
      <template #foot>
        <button class="btn btn--seal" @click="profile.open = false">关闭</button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { departmentsApi, rolesApi, systemsApi, usersApi } from '@/api';
import type {
  DepartmentView,
  PermissionOrigin,
  PersonType,
  RoleView,
  SystemView,
  UserPage,
  UserView,
} from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import Toggle from '@/components/Toggle.vue';
import Pager from '@/components/Pager.vue';
import EmptyState from '@/components/EmptyState.vue';
import { can, canVisit, session } from '@/stores/session';
import { confirmDanger } from '@/stores/confirm';
import { showTechnical } from '@/stores/display';
import { toast } from '@/stores/toast';
import { readRoleApps, roleAppLabel } from '@/utils/applicationScope';
import { departmentOptions } from '@/utils/departments';
import { PERSON_TYPES, personTypeText } from '@/utils/labels';
import { pathText, roleNames } from '@/utils/origins';

const rolesByUser = ref<Record<number, RoleView[]>>({});
let loadVersion = 0;
const page = ref<UserPage>({ page: 1, pageSize: 20, total: 0, items: [] });
const keyword = ref('');
const loading = ref(false);
const busy = ref(false);
const departments = ref<DepartmentView[]>([]);

/** 登记、改资料、启停、重设密码、注销都要“维护用户”按钮；给人分配角色也是。 */
const writable = computed(() => can('rbac.users.write'));
const grantWritable = computed(() => can('rbac.users.write') || can('rbac.grants.write'));
const canGrant = computed(() => canVisit('/grants') || grantWritable.value);
const canEffective = computed(() => canVisit('/effective'));
const deptOptions = computed(() => departmentOptions(departments.value));
const today = new Date().toISOString().slice(0, 10);

const allRoles = ref<RoleView[]>([]);
const systems = ref<SystemView[]>([]);
const appsByRole = ref<Record<number, number[]>>({});
let metaLoaded = false;

const profile = reactive({
  open: false,
  tab: 'detail' as 'detail' | 'grants' | 'effective',
  user: null as UserView | null,
  granted: [] as RoleView[],
  draftRoleIds: [] as number[],
  origins: [] as PermissionOrigin[],
  applicationId: 0,
  loading: false,
  busy: false,
});
let profileVersion = 0;

const grantedIds = computed(() => new Set(profile.granted.map((r) => r.id)));
const draftIdSet = computed(() => new Set(profile.draftRoleIds));
const pendingGrantIds = computed(() => profile.draftRoleIds.filter((id) => !grantedIds.value.has(id)));
const pendingRevokeIds = computed(() =>
  profile.granted.map((r) => r.id).filter((id) => !draftIdSet.value.has(id)),
);
const hasGrantChanges = computed(() => pendingGrantIds.value.length > 0 || pendingRevokeIds.value.length > 0);
const coveredApps = computed(() => {
  const ids = new Set(profile.granted.flatMap((role) => appsByRole.value[role.id] ?? []));
  return systems.value.filter((system) => ids.has(system.id)).map((system) => system.name);
});
const roleGroups = computed(() => {
  const groups = new Map<string, RoleView[]>();
  for (const role of allRoles.value) {
    const ids = appsByRole.value[role.id] ?? [];
    if (profile.applicationId && !ids.includes(profile.applicationId)) continue;
    const label = roleAppLabel(ids, systems.value);
    const group = groups.get(label) ?? [];
    group.push(role);
    groups.set(label, group);
  }
  return [...groups].map(([name, roles]) => ({ name, roles }));
});
const scopeSystems = computed(() => {
  const result = [...systems.value];
  for (const { permission } of profile.origins) {
    if (!result.some((app) => app.id === permission.systemId)) {
      result.push({ id: permission.systemId, name: `接入应用 ${result.length + 1}`, code: '', baseUrl: null, enabled: true });
    }
  }
  return result;
});
const visibleOrigins = computed(() =>
  profile.origins.filter((entry) => !profile.applicationId || entry.permission.systemId === profile.applicationId),
);
const roleNameMap = computed(() => roleNames(profile.origins, allRoles.value));

function systemName(id: number): string {
  return scopeSystems.value.find((s) => s.id === id)?.name ?? '应用';
}

const editor = reactive({
  open: false,
  id: 0,
  form: {
    username: '',
    displayName: '',
    password: '',
    personType: 'EMPLOYEE' as PersonType,
    departmentId: null as number | null,
    expiresOn: '',
  },
});

const pwd = reactive({ open: false, id: 0, name: '', password: '' });

const canSave = computed(() => {
  const f = editor.form;
  if (!f.displayName) return false;
  if (!editor.id && (!f.username || !f.password)) return false;
  return f.personType === 'EMPLOYEE' || !!f.expiresOn;
});

function isSelf(u: UserView): boolean {
  return u.id === session.state.user?.id;
}

function departmentLabel(id: number | null): string {
  return deptOptions.value.find((d) => d.id === id)?.label ?? '—';
}

function onTypeChange(): void {
  // 正式员工不设有效期，后端会拒绝带期限的正式员工
  if (editor.form.personType === 'EMPLOYEE') editor.form.expiresOn = '';
}

async function reload(toPage = page.value.page): Promise<void> {
  const version = ++loadVersion;
  loading.value = true;
  try {
    const data = await usersApi.page(toPage, page.value.pageSize, keyword.value);
    if (version !== loadVersion) return;
    page.value = data;
    rolesByUser.value = {};
    const roles = await Promise.all(data.items.map(async user => [user.id, await usersApi.roles(user.id)] as const));
    if (version === loadVersion) rolesByUser.value = Object.fromEntries(roles);
  } catch (error) {
    if (version === loadVersion) toast.fail(error);
  } finally {
    if (version === loadVersion) loading.value = false;
  }
}

function search(): void {
  void reload(1);
}

function openCreate(): void {
  editor.id = 0;
  editor.form = { username: '', displayName: '', password: '', personType: 'EMPLOYEE', departmentId: null, expiresOn: '' };
  editor.open = true;
}

function openEdit(u: UserView): void {
  editor.id = u.id;
  editor.form = {
    username: u.username,
    displayName: u.displayName,
    password: '',
    personType: u.personType ?? 'EMPLOYEE',
    departmentId: u.departmentId,
    expiresOn: u.expiresAt ? u.expiresAt.slice(0, 10) : '',
  };
  editor.open = true;
}

async function save(): Promise<void> {
  busy.value = true;
  try {
    const expiresOn = editor.form.personType === 'EMPLOYEE' ? null : editor.form.expiresOn || null;
    if (editor.id) {
      await usersApi.update(editor.id, {
        displayName: editor.form.displayName,
        departmentId: editor.form.departmentId,
        personType: editor.form.personType,
        expiresOn,
      });
      toast.ok('资料已更新');
    } else {
      await usersApi.create({ ...editor.form, expiresOn });
      toast.ok('用户已保存');
    }
    editor.open = false;
    void reload();
  } catch (e) {
    toast.fail(e);
  } finally {
    busy.value = false;
  }
}

async function toggle(u: UserView, enabled: boolean): Promise<void> {
  busy.value = true;
  try {
    await usersApi.status(u.id, enabled);
    toast.ok(enabled ? `已启用 ${u.displayName}` : `已停用 ${u.displayName}`);
    void reload();
  } catch (e) {
    toast.fail(e);
  } finally {
    busy.value = false;
  }
}

async function toggleAll(enabled: boolean): Promise<void> {
  if (busy.value) return;
  const actionLabel = enabled ? '全部启用' : '全部停用';
  if (
    !(await confirmDanger(
      actionLabel,
      `确认将全部可操作用户（共 ${page.value.total} 名用户，自动跳过系统保护账号与本人）${enabled ? '启用' : '停用'}？`,
      actionLabel,
    ))
  ) {
    return;
  }
  busy.value = true;
  try {
    const res = await usersApi.statusAll(enabled);
    toast.ok(`已${enabled ? '启用' : '停用'} ${res.changed} 名用户`);
    await reload();
  } catch (e) {
    toast.fail(e);
  } finally {
    busy.value = false;
  }
}

function openPassword(u: UserView): void {
  pwd.id = u.id;
  pwd.name = u.displayName;
  pwd.password = '';
  pwd.open = true;
}

async function savePassword(): Promise<void> {
  busy.value = true;
  try {
    await usersApi.setPassword(pwd.id, pwd.password);
    toast.ok('密码已重设');
    pwd.open = false;
  } catch (e) {
    toast.fail(e);
  } finally {
    busy.value = false;
  }
}

async function remove(u: UserView): Promise<void> {
  if (!(await confirmDanger('注销用户', `注销「${u.displayName}（${u.username}）」？此操作不可撤回。`, '注销'))) return;
  try {
    await usersApi.remove(u.id);
    toast.ok('用户已注销');
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

async function ensureRoleMetadata(): Promise<void> {
  if (metaLoaded) return;
  try {
    const [roleList, systemList] = await Promise.all([
      rolesApi.list().catch(() => [] as RoleView[]),
      systemsApi.list().catch(() => [] as SystemView[]),
    ]);
    allRoles.value = roleList;
    systems.value = systemList;
    if (roleList.length) {
      appsByRole.value = await readRoleApps(roleList, systemList).catch(() => ({}));
    }
    metaLoaded = true;
  } catch {
    /* 元数据加载失败时保留空态 */
  }
}

async function refreshProfileUser(u: UserView): Promise<void> {
  const version = ++profileVersion;
  profile.loading = true;
  try {
    const [assigned, origins] = await Promise.all([
      usersApi.roles(u.id),
      usersApi.origins(u.id).catch(() => [] as PermissionOrigin[]),
    ]);
    if (version !== profileVersion) return;
    profile.granted = assigned;
    profile.draftRoleIds = assigned.map((r) => r.id);
    profile.origins = origins;
    rolesByUser.value = { ...rolesByUser.value, [u.id]: assigned };
  } catch (e) {
    if (version === profileVersion) toast.fail(e);
  } finally {
    if (version === profileVersion) profile.loading = false;
  }
}

async function openProfile(u: UserView, tab: 'detail' | 'grants' | 'effective'): Promise<void> {
  profile.user = u;
  profile.tab = tab;
  profile.applicationId = 0;
  profile.granted = rolesByUser.value[u.id] ?? [];
  profile.draftRoleIds = profile.granted.map((r) => r.id);
  profile.origins = [];
  profile.open = true;
  void ensureRoleMetadata();
  await refreshProfileUser(u);
}

function roleBadgeText(roleId: number): string {
  const inDraft = draftIdSet.value.has(roleId);
  const inSaved = grantedIds.value.has(roleId);
  if (inDraft && inSaved) return '已分配';
  if (inDraft && !inSaved) return '待授予';
  if (!inDraft && inSaved) return '待收回';
  return '未分配';
}

function toggleDraftRole(r: RoleView): void {
  if (profile.busy || profile.loading || !grantWritable.value) return;
  if (draftIdSet.value.has(r.id)) {
    profile.draftRoleIds = profile.draftRoleIds.filter((id) => id !== r.id);
  } else {
    profile.draftRoleIds = [...profile.draftRoleIds, r.id];
  }
}

function resetDraftRoles(): void {
  profile.draftRoleIds = profile.granted.map((r) => r.id);
}

async function confirmGrants(): Promise<void> {
  const user = profile.user;
  if (!user || profile.busy || profile.loading || !grantWritable.value || !hasGrantChanges.value) return;
  profile.busy = true;
  try {
    for (const roleId of pendingGrantIds.value) {
      await usersApi.grantRole(user.id, roleId);
    }
    for (const roleId of pendingRevokeIds.value) {
      await usersApi.revokeRole(user.id, roleId);
    }
    toast.ok(`已更新 ${user.displayName} 的角色授权`);
    if (profile.user?.id === user.id) await refreshProfileUser(user);
  } catch (e) {
    toast.fail(e);
    if (profile.user?.id === user.id) await refreshProfileUser(user);
  } finally {
    profile.busy = false;
  }
}

function openEditFromProfile(): void {
  if (!profile.user) return;
  const u = profile.user;
  profile.open = false;
  openEdit(u);
}

function openPasswordFromProfile(): void {
  if (!profile.user) return;
  const u = profile.user;
  profile.open = false;
  openPassword(u);
}

onMounted(async () => {
  void reload(1);
  try {
    departments.value = await departmentsApi.list();
  } catch (e) {
    toast.fail(e);
  }
});
</script>

<style scoped>
.user-link {
  border: 0;
  padding: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
  text-align: left;
  text-decoration: underline;
  text-decoration-color: rgba(15, 118, 110, 0.35);
  text-underline-offset: 3px;
}

.user-link:hover {
  color: var(--seal);
  text-decoration-color: var(--seal);
}

.profile-tabs {
  display: flex;
  gap: 8px;
  padding-bottom: 12px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--line);
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 20px;
}

.detail-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: var(--paper-2, rgba(33, 29, 22, 0.02));
  border: 1px solid var(--line);
  border-radius: 8px;
}

.detail-item--full {
  grid-column: 1 / -1;
}

.detail-item__label {
  font-size: 12px;
  color: var(--ink-soft);
}

.detail-item__value {
  font-size: 14px;
  color: var(--ink);
  word-break: break-word;
}

.role-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 12px;
}

.role-card {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 12px;
  text-align: left;
  background: white;
  color: var(--ink);
  border: 1px solid var(--line);
  border-radius: 8px;
  cursor: pointer;
}

.role-card strong {
  flex: 1;
  text-align: left;
}

.role-card--on {
  border-color: #99f6e4;
  background: #f0fdfa;
}

.role-card--pending {
  border-style: dashed;
  border-color: #0f766e;
}

.grant-actions {
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
  gap: 8px;
  align-items: center;
}

.role-card:disabled {
  cursor: default;
}

.grant-group h3 {
  font-size: 14px;
  color: var(--ink-soft);
}

@media (max-width: 700px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}
</style>

<style>
.trace-list {
  padding: 8px 4px;
}

.trace {
  border-bottom: 1px solid var(--line);
  padding: 12px 0;
}

.trace:last-child {
  border-bottom: 0;
}

.trace__head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.trace__sources {
  margin: 8px 0 2px 16px;
  border-left: 2px solid var(--line);
  padding-left: 14px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.trace__source {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  color: var(--ink-soft);
}

.trace__path {
  font-size: 12px;
  color: #3730a3;
  background: #e0e7ff;
  border-radius: 999px;
  padding: 1px 10px;
}
</style>
