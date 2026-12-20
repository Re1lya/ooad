<template>
  <div>
    <PageHead title="职责约束" subtitle="维护 RBAC2 的基数、互斥和先决关系，并查看授权完整性异常。">
      <template #actions><button v-if="writable" class="btn btn--seal" @click="openCreate">新建约束</button></template>
    </PageHead>
    <div class="split-workspace">
      <section class="panel">
        <div class="panel__head"><strong class="panel__title">约束规则</strong><span class="muted small">启用规则会参与每次授权校验</span></div>
        <div v-if="rules.length" class="panel__body">
          <div v-for="rule in rules" :key="rule.id" class="detail-item row row--between">
            <div><strong>{{ kindLabel(rule) }}</strong><div class="muted small">{{ scopeLabel(rule) }}<span v-if="rule.kind === 'LIMIT'"> · 上限 {{ rule.maximum }}</span><span v-else-if="rule.kind === 'SSD'"> · 最多同时持有 {{ rule.maximum ?? 1 }} 项</span><span v-if="rule.members.length"> · {{ memberLabel(rule) }}</span></div></div>
            <div class="row" style="gap: 8px"><button v-if="writable" class="btn btn--ghost btn--sm" @click="toggle(rule)">{{ rule.enabled ? '停用' : '启用' }}</button><button v-if="writable" class="btn btn--danger-ghost btn--sm" @click="remove(rule)">删除</button><span class="stamp" :class="rule.enabled ? 'stamp--on' : ''">{{ rule.enabled ? '已启用' : '已停用' }}</span></div>
          </div>
        </div>
        <EmptyState v-else glyph="规" text="暂无职责约束" hint="创建规则后，角色分配和权限授予会自动执行约束检查。" />
      </section>
      <section class="panel">
        <div class="panel__head"><strong class="panel__title">完整性异常</strong><button v-if="alerts.length" class="btn btn--ghost btn--sm" @click="load">刷新</button></div>
        <div v-if="alerts.length" class="panel__body"><div v-for="alert in alerts" :key="`${alert.table}-${alert.id}`" class="detail-item row row--between"><span><b>{{ alert.table }}</b><span class="muted small"> #{{ alert.id }}</span></span><button v-if="canResign" class="btn btn--danger-ghost btn--sm" @click="resign(alert)">确认重签</button></div></div>
        <EmptyState v-else glyph="✓" text="暂无完整性异常" hint="签名异常的授权记录会在这里显示。" />
      </section>
    </div>
    <Modal :open="editor.open" title="新建约束" @close="editor.open = false">
      <div class="field"><label>约束类型 <b>*</b></label><select aria-label="约束类型" v-model="editor.kind" @change="resetMembers" class="select"><option value="LIMIT">直接授权上限</option><option value="SSD">互斥职责</option><option value="REQUIRES">先决职责</option></select></div>
      <div class="field"><label>约束范围 <b>*</b></label><select aria-label="约束范围" v-model="editor.scope" @change="resetMembers" class="select"><option value="ROLE">用户的角色</option><option v-if="editor.kind === 'LIMIT'" value="USERS">角色的用户</option><option value="PERMISSION">角色的权限</option></select></div>
      <div v-if="editor.kind === 'LIMIT'" class="field"><label for="maximum">直接授权上限 <b>*</b></label><input id="maximum" v-model.number="editor.maximum" class="input" type="number" min="1" max="2147483647" /></div>
      <div v-if="editor.kind !== 'LIMIT' || editor.scope !== 'ROLE'" class="field"><label>{{ editor.kind === 'REQUIRES' ? '先决项、目标项' : editor.kind === 'SSD' ? '互斥成员（至少两项）' : '约束成员' }} <b>*</b></label><div class="member-grid"><select v-for="i in slots" :key="i" :aria-label="memberAria(i - 1)" v-model.number="editor.members[i - 1]" class="select"><option :value="0">选择{{ memberName(i - 1) }}</option><option v-for="item in memberOptions" :key="item.id" :value="item.id">{{ item.label }}</option></select></div><div v-if="editor.kind === 'SSD'" class="row" style="gap: 8px; margin-top: 8px"><button type="button" class="btn btn--ghost btn--sm" @click="editor.members.push(0)">添加成员</button><button type="button" class="btn btn--ghost btn--sm" :disabled="editor.members.length <= 2" @click="removeMember">移除最后一项</button></div></div>
      <div v-if="editor.kind === 'SSD'" class="field"><label for="threshold">最多同时持有 <b>*</b></label><input id="threshold" v-model.number="editor.threshold" class="input" type="number" min="1" :max="editor.members.length - 1" /></div>
      <p class="notice notice--tip">{{ editor.kind === 'REQUIRES' ? '先拥有第一项，才能获得第二项。' : editor.kind === 'SSD' ? '同一对象最多同时拥有其中几项，包括继承所得；填 1 即两两互斥。按角色的权限计时，同一用户全部角色的权限合并计算。' : '只计算直接分配，不计入继承所得。' }}若现有授权与规则冲突，规则不会保存。</p>
      <template #foot><button class="btn" @click="editor.open = false">取消</button><button class="btn btn--seal" :disabled="!valid || saving" @click="create">{{ saving ? '创建中…' : '创建并启用' }}</button></template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { dutiesApi, permissionsApi, rolesApi } from '@/api';
import type { Duty, DutyInput, AlertRow } from '@/api';
import type { PermissionView, RoleView } from '@/api/types';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import EmptyState from '@/components/EmptyState.vue';
import { confirmDanger } from '@/stores/confirm';
import { toast } from '@/stores/toast';
import { can, session } from '@/stores/session';

const rules = ref<Duty[]>([]); const alerts = ref<AlertRow[]>([]); const roles = ref<RoleView[]>([]); const permissions = ref<PermissionView[]>([]);
const writable = computed(() => can('rbac.constraints.write')); const canResign = computed(() => can('rbac.constraints.resign') && !!session.state.user?.administrator);
/** 创建请求未返回前不能再次提交，避免连点建出两条相同的规则。 */
const saving = ref(false);
const editor = reactive({ open: false, kind: 'LIMIT' as DutyInput['kind'], scope: 'ROLE' as DutyInput['scope'], maximum: 100, threshold: 1, members: [0, 0] as number[] });
function resetMembers() {
  editor.members = [0, 0];
  editor.threshold = 1;
  if (editor.kind !== 'LIMIT' && editor.scope === 'USERS') editor.scope = 'ROLE';
}
function removeMember() {
  editor.members.pop();
  editor.threshold = Math.min(editor.threshold, editor.members.length - 1);
}
const ORDINALS = '一二三四五六七八九十';
/** 直接授权上限只选一个角色；先决规则两项；互斥规则可以增加成员。 */
const slots = computed(() => (editor.kind === 'LIMIT' ? 1 : editor.members.length));
function memberName(i: number) {
  if (editor.kind === 'LIMIT') return '指定角色';
  if (editor.kind === 'REQUIRES') return i === 0 ? '先决项' : '目标项';
  return '第' + (ORDINALS[i] ?? String(i + 1)) + '个成员';
}
function memberAria(i: number) {
  if (editor.kind === 'LIMIT') return '指定角色';
  return i === 0 ? '第一个成员或先决项' : i === 1 ? '第二个成员或目标项' : memberName(i);
}
function candidates(rule: Pick<DutyInput, 'scope' | 'kind'>) {
  return rule.scope === 'PERMISSION' && rule.kind !== 'LIMIT' ? permissions.value : roles.value;
}
const memberOptions = computed(() => candidates(editor).map(item => ({ id: item.id, label: item.name + ' · ' + item.code })));
const valid = computed(() => {
  if (editor.kind === 'LIMIT') return Number.isInteger(editor.maximum) && editor.maximum > 0 && editor.maximum <= 2147483647 && (editor.scope === 'ROLE' || editor.members[0] > 0);
  const distinct = editor.members.every(id => id > 0) && new Set(editor.members).size === editor.members.length;
  if (editor.kind === 'REQUIRES') return distinct;
  return distinct && Number.isInteger(editor.threshold) && editor.threshold >= 1 && editor.threshold < editor.members.length;
});
function kindLabel(r: Duty) { return r.kind === 'LIMIT' ? '直接授权上限' : r.kind === 'SSD' ? '互斥职责' : '先决职责'; }
function scopeLabel(r: Duty) { return r.scope === 'ROLE' ? '按用户角色' : r.scope === 'USERS' ? '按角色用户' : '按角色权限'; }
function memberLabel(r: Duty) { const source = candidates(r); return r.members.map(id => source.find(x => x.id === id)?.name ?? `#${id}`).join(r.kind === 'REQUIRES' ? ' → ' : '、'); }
async function load() { try { [rules.value, alerts.value, roles.value, permissions.value] = await Promise.all([dutiesApi.list(), dutiesApi.alerts(), rolesApi.list(), permissionsApi.list()]); } catch (e) { toast.fail(e); } }
function openCreate() { editor.kind = 'LIMIT'; editor.scope = 'ROLE'; editor.maximum = 100; editor.threshold = 1; editor.members = [0, 0]; editor.open = true; }
async function create() { if (saving.value) return; saving.value = true; try { const members = editor.kind === 'LIMIT' && editor.scope === 'ROLE' ? [] : editor.members.filter(Boolean); await dutiesApi.create({ kind: editor.kind, scope: editor.scope, maximum: editor.kind === 'LIMIT' ? editor.maximum : editor.kind === 'SSD' ? editor.threshold : null, members }); editor.open = false; toast.ok('约束已创建并启用'); await load(); } catch (e) { toast.fail(e); } finally { saving.value = false; } }
async function toggle(rule: Duty) { try { await dutiesApi.status(rule.id, !rule.enabled); toast.ok(rule.enabled ? '约束已停用' : '约束已启用'); await load(); } catch (e) { toast.fail(e); } }
async function remove(rule: Duty) { if (!(await confirmDanger('删除约束', `确认删除「${kindLabel(rule)}」？`, '确认删除'))) return; try { await dutiesApi.remove(rule.id); toast.ok('约束已删除'); await load(); } catch (e) { toast.fail(e); } }
async function resign(alert: AlertRow) { if (!(await confirmDanger('重签完整性异常', `确认已核对 ${alert.table} #${alert.id} 的原始数据？`, '确认重签'))) return; try { await dutiesApi.resign(alert); toast.ok('记录已重签'); await load(); } catch (e) { toast.fail(e); } }
onMounted(load);
</script>
