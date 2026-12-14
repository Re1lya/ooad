<template>
  <div>
    <PageHead title="前端权限" subtitle="查看菜单、按钮与后端接口的绑定关系。">
      <template #actions><button v-if="writable" class="btn btn--seal" :disabled="!systems.length" @click="openCreate(null)">登记权限</button></template>
    </PageHead>
    <AppScope v-model="systemId" :systems="systems" />
    <div class="split-workspace">
      <section class="panel" aria-label="菜单与按钮">
        <div class="panel__head"><strong class="panel__title">菜单与按钮</strong><span class="muted small">{{ flatPerms.length }} 项</span></div>
        <div v-if="loading" class="panel__body muted" role="status">正在读取权限映射…</div>
        <EmptyState v-else-if="!flatPerms.length" text="该视角暂无前端权限" />
        <button v-for="entry in flatPerms" :key="entry.id" type="button" class="perm-row"
          :aria-pressed="selectedId === entry.id" :style="{ paddingInlineStart: `${13 + entry.depth * 16}px` }" @click="select(entry.id)">
          <span class="perm-name"><b>{{ entry.name }}</b><span class="small muted">{{ entry.type === 'MENU' ? '菜单' : '按钮' }}<template v-if="!systemId"> · {{ systemName(entry.systemId) }}</template></span></span>
          <span v-if="!mapped[entry.id]" class="chip">待核对</span>
          <span v-else-if="entry.type === 'MENU' && entry.childCount && !mapped[entry.id]?.length" class="chip">目录菜单 · {{ entry.childCount }} 项子权限</span>
          <span v-else class="chip" :class="mapped[entry.id]?.length ? 'status-ok' : 'status-warn'">{{ mapped[entry.id]?.length ? `已关联 ${mapped[entry.id]?.length} 个接口` : '未关联接口' }}</span>
        </button>
      </section>
      <section class="panel" aria-label="API 权限映射">
        <div class="panel__head"><strong class="panel__title">API 权限映射</strong></div>
        <div v-if="selected" class="panel__body">
          <div class="row wrap">
            <h2 class="mapping-title grow">{{ selected.name }}</h2>
            <span v-if="isBuiltInPermission(systemCodeFor(selected.systemId), selected.code)" class="chip">内置</span>
            <span class="chip" :class="selected.active ? 'status-ok' : 'status-off'">{{ selected.active ? '已启用' : '已停用' }}</span>
            <button v-if="writable && selected.type === 'MENU'" class="btn btn--sm" @click="openCreate(selected)">新建下级权限</button>
            <button v-if="writable" class="btn btn--sm" @click="openEdit(selected)">编辑</button>
            <button v-if="writable && !isBuiltInPermission(systemCodeFor(selected.systemId), selected.code)" class="btn btn--sm" @click="flip(selected)">{{ selected.active ? '停用' : '启用' }}</button>
            <button v-if="writable && !isBuiltInPermission(systemCodeFor(selected.systemId), selected.code)" class="btn btn--danger-ghost btn--sm" @click="remove(selected)">删除</button>
          </div>
          <p class="muted small mapping-sub">{{ systemName(selected.systemId) }}<template v-if="selected.menuPath"> · {{ selected.menuPath }}</template></p>
          <TechnicalCodes :values="[selected.code]" />
          <h3>已绑定接口 <span class="chip status-ok">{{ bound.length }}</span></h3>
          <p v-if="!bound.length" class="muted">当前权限暂无已绑定接口。</p>
          <ul v-else class="detail-list">
            <li v-for="resource in bound" :key="resource.id" class="detail-item row">
              <div class="grow"><strong>{{ resource.name }}</strong><div class="mono small muted">{{ resource.method }} {{ resource.path }}</div><TechnicalCodes :values="[resource.code, resource.operationId]" /></div>
              <button v-if="bindableByMe" class="btn btn--danger-ghost btn--sm" :disabled="busy || loading" @click="updateBinding(resource, false)">解绑</button>
            </li>
          </ul>
          <template v-if="bindableByMe">
            <h3>关联同应用接口</h3>
            <input v-model.trim="keyword" type="search" aria-label="搜索同应用接口" class="input" placeholder="搜索接口名称、方法或路径" />
            <ul class="detail-list mt8 mapping-results">
              <li v-for="resource in bindable" :key="resource.id" class="detail-item row">
                <div class="grow"><strong>{{ resource.name }}</strong><div class="mono small muted">{{ resource.method }} {{ resource.path }}</div><TechnicalCodes :values="[resource.code, resource.operationId]" /></div>
                <button class="btn btn--sm" :disabled="busy || loading" @click="updateBinding(resource, true)">绑定接口</button>
              </li>
            </ul>
            <p v-if="!bindable.length" class="muted">没有匹配的未绑定接口。</p>
          </template>
        </div>
        <EmptyState v-else text="选择一个菜单或按钮" hint="在此查看已绑定接口并维护映射。" />
      </section>
    </div>
    <!-- 登记/编辑权限 -->
    <Modal :open="editor.open" :title="editor.id ? '修改权限' : '登记权限'" @close="editor.open = false">
      <div v-if="!editor.id && !editor.parentId" class="field"><label>所属应用</label><select v-model="editor.systemId" class="select"><option v-for="app in systems" :key="app.id" :value="app.id">{{ app.name }}</option></select></div>
      <div class="grid2">
        <div class="field">
          <label>权限码 <b>*</b></label>
          <input v-model.trim="editor.code" class="input mono" :disabled="!!editor.id" placeholder="如 course:list" />
        </div>
        <div class="field">
          <label>名称 <b>*</b></label>
          <input v-model.trim="editor.name" class="input" placeholder="如 课程列表" />
        </div>
        <div class="field">
          <label>类型</label>
          <select v-model="editor.type" class="select" :disabled="editor.builtIn">
            <option value="MENU">菜单</option>
            <option value="BUTTON">按钮</option>
          </select>
        </div>
        <div class="field">
          <label>父级权限</label>
          <select v-model="editor.parentId" class="select" :disabled="editor.builtIn">
            <option :value="null">无（顶层）</option>
            <option v-for="p in flatPerms.filter((x) => x.id !== editor.id && x.type === 'MENU' && x.systemId === editor.systemId)" :key="p.id" :value="p.id">
              {{ '　'.repeat(p.depth) }}{{ p.name }}
            </option>
          </select>
        </div>
      </div>
      <div class="field">
        <label>菜单路径</label>
        <input v-model.trim="editor.menuPath" class="input mono" :disabled="editor.builtIn" placeholder="如 /courses（按钮可留空）" />
        <p v-if="editor.builtIn" class="faint small">内置菜单与按钮只能改名：类型、父级与菜单路径不可修改，否则所有人都会进不了控制台。</p>
      </div>
      <template #foot>
        <button class="btn" @click="editor.open = false">取消</button>
        <button class="btn btn--seal" :disabled="!editor.name || (!editor.id && !editor.code)" @click="save">保存</button>
      </template>
    </Modal>

  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { permissionsApi, resourcesApi, systemsApi } from '@/api';
import type { PermissionTree, PermissionView, ResourceView, SystemView } from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import EmptyState from '@/components/EmptyState.vue';
import { confirmDanger } from '@/stores/confirm';
import { toast } from '@/stores/toast';
import { can } from '@/stores/session';
import { isBuiltInPermission } from '@/utils/builtIn';
import { readPermissionBindings } from '@/utils/applicationScope';

const systems = ref<SystemView[]>([]);
const writable = computed(() => can('rbac.permissions.write'));
const bindableByMe = computed(() => writable.value || can('rbac.resources.write'));
const systemId = ref(0);
const tree = ref<PermissionTree[]>([]);
const allResources = ref<ResourceView[]>([]);
const mapped = ref<Record<number, ResourceView[]>>({});
const selectedId = ref(0);
const keyword = ref('');
const loading = ref(false);
const busy = ref(false);
let loadVersion = 0;
const editor = reactive({ open: false, id: 0, systemId: 0, code: '', name: '', type: 'MENU', menuPath: '', parentId: null as number | null, builtIn: false });
const flatPerms = computed(() => flatten(tree.value));
const selected = computed(() => flatPerms.value.find(p => p.id === selectedId.value));
const bound = computed(() => mapped.value[selectedId.value] ?? []);
const bindable = computed(() => {
  const q = keyword.value.toLowerCase();
  const ids = new Set(bound.value.map(r => r.id));
  return allResources.value.filter(r => r.systemId === selected.value?.systemId && !ids.has(r.id) &&
    `${r.name} ${r.method} ${r.path}`.toLowerCase().includes(q));
});

function flatten(nodes: PermissionTree[], depth = 0): (PermissionView & { depth: number; childCount: number })[] {
  return nodes.flatMap(node => [{ ...node.permission, depth, childCount: node.children.length }, ...flatten(node.children, depth + 1)]);
}

function systemName(id: number): string { return systems.value.find(app => app.id === id)?.name ?? '应用'; }
function systemCodeFor(id: number): string { return systems.value.find(app => app.id === id)?.code ?? ''; }
function select(id: number): void { selectedId.value = id; keyword.value = ''; }

/** 加载当前视角，忽略快速切换后已失效的旧响应。 */
async function reload(): Promise<void> {
  const version = ++loadVersion;
  loading.value = true;
  try {
    const scope = systems.value.filter(app => !systemId.value || app.id === systemId.value);
    const [groups, resources] = await Promise.all([Promise.all(scope.map(app => permissionsApi.tree(app.id))), resourcesApi.list()]);
    if (version !== loadVersion) return;
    tree.value = groups.flat();
    allResources.value = resources;
    if (!selected.value) select(flatPerms.value[0]?.id ?? 0);
    mapped.value = {};
    const bindings = await readPermissionBindings(flatPerms.value);
    if (version === loadVersion) mapped.value = bindings;
  } catch (error) { if (version === loadVersion) toast.fail(error); }
  finally { if (version === loadVersion) loading.value = false; }
}

function openCreate(parent: PermissionView | null): void {
  Object.assign(editor, { open: true, id: 0, systemId: parent?.systemId ?? (systemId.value || systems.value[0]?.id || 0), code: '', name: '', type: parent ? 'BUTTON' : 'MENU', menuPath: '', parentId: parent?.id ?? null, builtIn: false });
}

function openEdit(p: PermissionView): void {
  Object.assign(editor, { open: true, id: p.id, systemId: p.systemId, code: p.code, name: p.name, type: p.type, menuPath: p.menuPath ?? '', parentId: p.parentId, builtIn: isBuiltInPermission(systemCodeFor(p.systemId), p.code) });
}

async function save(): Promise<void> {
  try {
    const data = { name: editor.name, type: editor.type, menuPath: editor.menuPath || null, parentId: editor.parentId };
    if (editor.id) await permissionsApi.update(editor.id, data);
    else await permissionsApi.create({ ...data, systemId: editor.systemId, code: editor.code });
    editor.open = false;
    toast.ok('权限已保存');
    await reload();
  } catch (error) { toast.fail(error); }
}

async function flip(p: PermissionView): Promise<void> {
  try { await permissionsApi.status(p.id, !p.active); await reload(); } catch (error) { toast.fail(error); }
}

async function remove(p: PermissionView): Promise<void> {
  if (!(await confirmDanger('删除权限', `删除「${p.name}」？仍有下级权限、角色授权或接口绑定时需先解除。`, '删除'))) return;
  try { await permissionsApi.remove(p.id); toast.ok('权限已删除'); await reload(); } catch (error) { toast.fail(error); }
}

async function updateBinding(resource: ResourceView, bind: boolean): Promise<void> {
  const permission = selected.value;
  if (!permission || busy.value || loading.value || !bindableByMe.value || permission.systemId !== resource.systemId) return;
  const version = loadVersion;
  busy.value = true;
  try {
    if (bind) await permissionsApi.bindResource(permission.id, resource.id);
    else await permissionsApi.unbindResource(permission.id, resource.id);
    const resources = await permissionsApi.resources(permission.id);
    if (version === loadVersion) mapped.value[permission.id] = resources;
    else await reload();
    toast.ok(bind ? '接口已绑定' : '接口已解绑');
  } catch (error) { toast.fail(error); }
  finally { busy.value = false; }
}

watch(systemId, () => { mapped.value = {}; void reload(); });
onMounted(async () => {
  try { systems.value = await systemsApi.list(); await reload(); } catch (error) { toast.fail(error); }
});
</script>

<style scoped>
section[aria-label="菜单与按钮"] { max-height: min(78vh, 780px); overflow: auto; }
@media (max-width: 899px) { section[aria-label="菜单与按钮"] { max-height: 360px; } }
.perm-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; width: 100%; padding: 10px 12px; border: 0; border-bottom: 1px solid var(--line); border-left: 3px solid transparent; background: white; color: var(--ink); text-align: left; font: inherit; cursor: pointer; }
.perm-row:hover { background: #f6f8fa; }
.perm-row[aria-pressed='true'] { background: #f0fdfa; border-left-color: #0f766e; }
.perm-name { display: grid; }
.mapping-title { font-size: 20px; margin: 0; }
@media (max-width: 520px) { .mapping-title { flex-basis: 100%; } }
.mapping-sub { margin: 4px 0; }
.mapping-results { max-height: 330px; overflow: auto; }
</style>
