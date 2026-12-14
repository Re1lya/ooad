<template>
  <div>
    <PageHead title="继承图谱" subtitle="沿箭头查看权限从哪个角色继承。" />
    <AppScope v-model="applicationId" :systems="systems" />
    <div class="split-workspace hierarchy-workspace">
    <div class="panel graph-panel">
      <EmptyState v-if="!visibleRoles.length" glyph="谱" text="该视角暂无角色" hint="可切换应用或到角色页新建。" />
      <svg v-else :viewBox="`0 0 ${W} ${H}`" class="graph" role="group" aria-label="角色继承关系图">
        <defs>
          <marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
            <path d="M 0 0 L 10 5 L 0 10 z" fill="#3730a3" />
          </marker>
        </defs>

        <!-- 继承边 -->
        <g v-for="e in laidEdges" :key="`${e.from.id}-${e.to.id}`">
          <path :d="e.d" class="edge" :class="{ 'edge--active': related.has(e.from.id) && related.has(e.to.id) }" />
        </g>

        <!-- 角色节点 -->
        <g v-for="n in laidNodes" :key="n.role.id" class="node" role="button" tabindex="0" :aria-label="n.role.name" :aria-pressed="selectedId === n.role.id" @click="pick(n.role.id)" @keydown.enter.prevent="pick(n.role.id)" @keydown.space.prevent="pick(n.role.id)" :transform="`translate(${n.x}, ${n.y})`">
          <rect :width="NW" :height="NH" rx="4" class="node-box" :class="{ 'node-box--off': !n.role.enabled, 'node-box--selected': selectedId === n.role.id, 'node-box--related': related.has(n.role.id) }" />
          <text :x="NW / 2" y="23" class="node-name">{{ n.role.name }}</text>
          <text :x="NW / 2" y="42" class="node-code">{{ labelFor(n.role.id) }}</text>
          <text :x="NW / 2" y="57" class="node-code">{{ appsByRole[n.role.id]?.length && permissionCounts[n.role.id]?.length === 0 ? '基础身份角色' : `${(permissionCounts[n.role.id] ?? []).filter(id => !applicationId || id === applicationId).length} 项有效权限` }}</text>
          <circle :cx="NW - 11" cy="11" r="3.5" :fill="n.role.enabled ? '#0f766e' : '#be123c'"><title>{{ n.role.enabled ? '已启用' : '已停用' }}</title></circle>
        </g>
      </svg>
      <p v-if="visibleRoles.length" class="graph-note muted small">箭头从继承方指向权限来源。点击角色查看其继承链。</p>
    </div>
    <section class="panel" aria-label="角色权限透视">
      <div class="panel__head"><strong class="panel__title">角色权限透视</strong><button v-if="writable" class="btn btn--seal btn--sm" @click="openLink">新建继承关系</button></div>
      <div v-if="selectedRole" class="panel__body">
        <h2 class="role-title">{{ selectedRole.name }}</h2><span class="chip" :class="selectedRole.enabled ? 'status-ok' : 'status-off'">{{ selectedRole.enabled ? '已启用' : '已停用' }}</span>
        <span class="chip">{{ labelFor(selectedRole.id) }}</span><TechnicalCodes :values="[selectedRole.code]" />
        <h3>上级继承者</h3>
        <p v-if="!incoming.length" class="muted">暂无上级继承者</p>
        <ul class="detail-list"><li v-for="edge in incoming" :key="edge.seniorRoleId" class="detail-item row row--between"><button class="btn btn--ghost btn--sm" @click="pick(edge.seniorRoleId)">{{ edge.seniorRoleName }}</button><button v-if="writable" class="btn btn--danger-ghost btn--sm" @click="askUnlink(edge)">解除</button></li></ul>
        <h3>下级权限来源</h3>
        <p v-if="!outgoing.length" class="muted">暂无下级权限来源</p>
        <ul class="detail-list"><li v-for="edge in outgoing" :key="edge.inheritedRoleId" class="detail-item row row--between"><button class="btn btn--ghost btn--sm" @click="pick(edge.inheritedRoleId)">{{ edge.inheritedRoleName }}</button><button v-if="writable" class="btn btn--danger-ghost btn--sm" @click="askUnlink(edge)">解除</button></li></ul>
        <div class="permission-groups">
        <section v-for="group in permissionGroups" :key="group.name">
          <h3>{{ group.name }} <span class="chip" :class="group.style">{{ group.entries.length }}</span></h3>
          <p v-if="!group.entries.length" class="muted">暂无权限</p>
          <ul class="detail-list"><li v-for="entry in group.entries" :key="entry.permission.id" class="detail-item"><strong>{{ entry.permission.name }}</strong><div v-if="group.inherited" class="muted small">来自 {{ entry.sources.filter(source => source.inherited).map(source => source.permissionRoleName).join('、') }}</div><TechnicalCodes :values="[entry.permission.code]" /></li></ul>
        </section>
        </div>
      </div>
      <EmptyState v-else text="选择角色查看权限" />
    </section>
    </div>

    <Modal :open="linker.open" title="新建继承关系" @close="linker.open = false">
      <div class="field">
        <label>高级角色（继承方）<b>*</b></label>
        <select v-model="linker.seniorId" class="select">
          <option :value="0" disabled>选择继承方</option>
          <option v-for="r in roles" :key="r.id" :value="r.id">{{ r.name }}</option>
        </select>
      </div>
      <div class="field">
        <label>被继承角色（权限来源）<b>*</b></label>
        <select v-model="linker.inheritedId" class="select">
          <option :value="0" disabled>选择被继承方</option>
          <option v-for="r in roles.filter((x) => x.id !== linker.seniorId)" :key="r.id" :value="r.id">
            {{ r.name }}
          </option>
        </select>
      </div>
      <p v-if="linker.seniorId && linker.inheritedId" class="notice notice--tip" style="margin: 0">
        「{{ nameOf(linker.seniorId) }}」将获得「{{ nameOf(linker.inheritedId) }}」的全部权限。
      </p>
      <template #foot>
        <button class="btn" @click="linker.open = false">取消</button>
        <button class="btn btn--seal" :disabled="!linker.seniorId || !linker.inheritedId" @click="link">确认建立</button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { hierarchyApi, rolesApi, systemsApi } from '@/api';
import type { HierarchyEdge, PermissionOrigin, RoleView, SystemView } from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import { readRoleApps, roleAppLabel } from '@/utils/applicationScope';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import EmptyState from '@/components/EmptyState.vue';
import { confirmDanger } from '@/stores/confirm';
import { toast } from '@/stores/toast';
import { can } from '@/stores/session';

/** 建立、解除继承都要“维护继承关系”按钮；没有的人只看图。 */
const writable = computed(() => can('rbac.hierarchy.write'));

const NW = 148; // 节点宽
const NH = 68; // 节点高
const GX = 60; // 横向间距
const GY = 84; // 纵向层距

const roles = ref<RoleView[]>([]);
const edges = ref<HierarchyEdge[]>([]);
const systems = ref<SystemView[]>([]);
const appsByRole = ref<Record<number, number[]>>({});
const permissionCounts = ref<Record<number, number[]>>({});
const applicationId = ref(0);
const selectedId = ref(0);
const origins = ref<PermissionOrigin[]>([]);
const selectedRole = computed(() => roles.value.find(role => role.id === selectedId.value));
const visibleRoles = computed(() => {
  if (!applicationId.value) return roles.value;
  const visible = new Set(roles.value.filter(role => appsByRole.value[role.id]?.includes(applicationId.value)).map(role => role.id));
  const descendants = [...visible];
  for (let index = 0; index < descendants.length; index++) {
    for (const edge of edges.value) {
      if (edge.seniorRoleId === descendants[index] && !visible.has(edge.inheritedRoleId)) {
        visible.add(edge.inheritedRoleId);
        descendants.push(edge.inheritedRoleId);
      }
    }
  }
  return roles.value.filter(role => visible.has(role.id));
});
const incoming = computed(() => edges.value.filter(edge => edge.inheritedRoleId === selectedId.value));
const outgoing = computed(() => edges.value.filter(edge => edge.seniorRoleId === selectedId.value));
const permissionGroups = computed(() => {
  const list = origins.value.filter(entry => !applicationId.value || entry.permission.systemId === applicationId.value);
  return [
    { name: '直接持有', inherited: false, style: 'status-ok', entries: list.filter(entry => entry.sources.some(source => !source.inherited)) },
    { name: '继承获得', inherited: true, style: 'status-inherited', entries: list.filter(entry => entry.sources.some(source => source.inherited)) },
  ];
});
const related = computed(() => {
  const result = new Set<number>();
  for (const reverse of [false, true]) {
    const walked = new Set<number>();
    const queue = [selectedId.value];
    while (queue.length) {
      const id = queue.pop()!;
      if (walked.has(id)) continue;
      walked.add(id);
      result.add(id);
      for (const edge of edges.value) if ((reverse ? edge.inheritedRoleId : edge.seniorRoleId) === id)
        queue.push(reverse ? edge.seniorRoleId : edge.inheritedRoleId);
    }
  }
  return result;
});

function labelFor(id: number): string { return roleAppLabel(appsByRole.value[id] ?? [], systems.value); }
function openLink(): void { Object.assign(linker, { open: true, seniorId: selectedId.value, inheritedId: 0 }); }
async function pick(id: number): Promise<void> {
  selectedId.value = id;
  origins.value = [];
  if (!id) return;
  try { const result = await rolesApi.effective(id); if (selectedId.value === id) origins.value = result; }
  catch (error) { toast.fail(error); }
}
watch(applicationId, () => { if (!visibleRoles.value.some(role => role.id === selectedId.value)) void pick(visibleRoles.value[0]?.id ?? 0); });
const linker = reactive({ open: false, seniorId: 0, inheritedId: 0 });

/** 最长路径分层：被继承者往下放。 */
const layers = computed<Map<number, number>>(() => {
  const depth = new Map<number, number>();
  const childOf = new Map<number, number[]>();
  const visibleIds = new Set(visibleRoles.value.map(role => role.id));
  for (const e of edges.value) {
    if (!visibleIds.has(e.seniorRoleId) || !visibleIds.has(e.inheritedRoleId)) continue;
    const arr = childOf.get(e.seniorRoleId) ?? [];
    arr.push(e.inheritedRoleId);
    childOf.set(e.seniorRoleId, arr);
  }
  const visit = (id: number, seen: Set<number>): number => {
    if (depth.has(id)) return depth.get(id)!;
    if (seen.has(id)) return 0; // 环兜底
    seen.add(id);
    const children = childOf.get(id) ?? [];
    const d = children.length ? Math.max(...children.map((c) => visit(c, seen))) + 1 : 0;
    depth.set(id, d);
    return d;
  };
  for (const r of visibleRoles.value) visit(r.id, new Set());
  // 翻转：高级在上（层 0 = 最深依赖链顶端）
  const max = Math.max(0, ...depth.values());
  const layer = new Map<number, number>();
  for (const [id, d] of depth) layer.set(id, max - d);
  return layer;
});

/** 按层分组：先分层，再定画布，最后摆位（顺序计算，互不循环）。 */
const groups = computed<Map<number, RoleView[]>>(() => {
  const byLayer = new Map<number, RoleView[]>();
  for (const r of visibleRoles.value) {
    const l = layers.value.get(r.id) ?? 0;
    byLayer.set(l, [...(byLayer.get(l) ?? []), r]);
  }
  return byLayer;
});

const layerCount = computed(() => Math.max(1, groups.value.size));
const maxRowWidth = computed(() => Math.max(1, ...[...groups.value.values()].map((g) => g.length)));

const W = computed(() => Math.max(720, maxRowWidth.value * (NW + GX) + GX));
const H = computed(() => layerCount.value * (NH + GY) + 40);

interface LaidNode {
  role: RoleView;
  x: number;
  y: number;
}

const laidNodes = computed<LaidNode[]>(() => {
  const out: LaidNode[] = [];
  for (const [layer, group] of groups.value) {
    const width = group.length * NW + (group.length - 1) * GX;
    group.forEach((role, i) => {
      out.push({ role, x: (W.value - width) / 2 + i * (NW + GX), y: 30 + layer * (NH + GY) });
    });
  }
  return out;
});

interface LaidEdge {
  from: RoleView;
  to: RoleView;
  d: string;
  mx: number;
  my: number;
}

const laidEdges = computed<LaidEdge[]>(() => {
  const pos = new Map(laidNodes.value.map((n) => [n.role.id, n]));
  return edges.value.flatMap((e) => {
    const a = pos.get(e.seniorRoleId);
    const b = pos.get(e.inheritedRoleId);
    if (!a || !b) return [];
    const x1 = a.x + NW / 2;
    const y1 = a.y + NH;
    const x2 = b.x + NW / 2;
    const y2 = b.y;
    const my = (y1 + y2) / 2;
    return [
      {
        from: a.role,
        to: b.role,
        d: `M ${x1} ${y1} C ${x1} ${my}, ${x2} ${my}, ${x2} ${y2 - 4}`,
        mx: (x1 + x2) / 2,
        my,
      },
    ];
  });
});

function nameOf(id: number): string {
  return roles.value.find((r) => r.id === id)?.name ?? '角色';
}

async function reload(): Promise<void> {
  try {
    [roles.value, edges.value] = await Promise.all([rolesApi.list(), hierarchyApi.edges()]);
    if (!selectedId.value) void pick(roles.value[0]?.id ?? 0);
    else void pick(selectedId.value);
    systems.value = await systemsApi.list().catch(() => []);
    appsByRole.value = await readRoleApps(roles.value, systems.value, (roleId, apps) => { permissionCounts.value[roleId] = apps; });
  } catch (e) {
    toast.fail(e);
  }
}

async function link(): Promise<void> {
  try {
    await hierarchyApi.link(linker.seniorId, linker.inheritedId);
    toast.ok(`已立继承：${nameOf(linker.seniorId)} → ${nameOf(linker.inheritedId)}`);
    linker.open = false;
    linker.seniorId = 0;
    linker.inheritedId = 0;
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

async function askUnlink(edge: HierarchyEdge): Promise<void> {
  if (!(await confirmDanger('解除继承', `解除「${edge.seniorRoleName} → ${edge.inheritedRoleName}」？经此关系取得的权限将失效。`, '解除'))) return;
  try { await hierarchyApi.unlink(edge.seniorRoleId, edge.inheritedRoleId); toast.ok('继承已解除'); await reload(); }
  catch (error) { toast.fail(error); }
}

onMounted(reload);
</script>

<style scoped>
.permission-groups { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.permission-groups ul { max-height: 340px; overflow: auto; }
@media (max-width: 500px) { .permission-groups { grid-template-columns: 1fr; } }
.hierarchy-workspace { grid-template-columns: minmax(0, 1.55fr) minmax(290px, 1fr); }
.graph-panel { overflow: auto; padding: 14px; background-color: #fff; background-image: linear-gradient(#f1f5f9 1px, transparent 1px), linear-gradient(90deg, #f1f5f9 1px, transparent 1px); background-size: 24px 24px; }
.graph { width: 100%; min-width: 540px; display: block; }
.edge { fill: none; stroke: #94a3b8; stroke-width: 1.5; marker-end: url(#arrow); }
.edge--active { stroke: #3730a3; stroke-width: 3; }
.node { cursor: pointer; }
.node-box { fill: #fff; stroke: #cbd5e1; }
.node-box--off { fill: #fff1f2; }
.node-box--related { stroke: #818cf8; }
.node-box--selected { fill: #f0fdfa; stroke: #0f766e; stroke-width: 2; }
.node-name, .node-code { text-anchor: middle; fill: #152132; font-size: 13px; }
.node-code { fill: #475569; font-size: 10px; }
.graph-note { margin: 4px 0; }
.role-title { margin: 0 0 6px; font-size: 20px; }
@media (max-width: 900px) { .hierarchy-workspace { grid-template-columns: minmax(0, 1fr); } }
</style>
