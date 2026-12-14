<template>
  <div>
    <PageHead title="API 资源" subtitle="查看登记的 API 和它们对应的前端权限。" seal="口">
      <template #actions>
        <input v-model.trim="keyword" class="input" style="width: 260px" :placeholder="showTechnical ? '搜索名称、路径或技术编码…' : '搜索接口名称或路径…'" />
        <button v-if="writable" class="btn btn--seal" @click="openCreate">登记资源</button>
      </template>
    </PageHead>

    <AppScope v-model="filterSystemId" :systems="systems" />
    <div class="row wrap mb16" role="group" aria-label="绑定状态">
      <button v-for="option in bindingOptions" :key="option.id" class="scope-option" :aria-pressed="bindingFilter === option.id" @click="bindingFilter = option.id">{{ option.name }}</button>
    </div>
    <div class="panel">
      <table class="ledger">
        <thead>
          <tr>
            <th>应用</th>
            <th>方法</th>
            <th>路径</th>
            <th>关联前端权限</th>
            <th>名称</th>
            <th>状态</th>
            <th style="width: 130px; text-align: right">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in filtered" :key="r.id">
            <td class="muted small" style="white-space: nowrap">{{ systemName(r.systemId) }}</td>
            <td><span class="chip mono" :class="methodClass(r.method)">{{ r.method }}</span></td>
            <td class="mono small">{{ r.path }}</td>
            <td><span v-if="!bindingsReady" class="muted small">等待核对</span><span v-else-if="!reverse[r.id]?.length" class="chip status-warn">未绑定前端权限</span><div v-else class="row wrap"><span v-for="p in reverse[r.id]" :key="p.id" class="chip status-ok">{{ p.name }}</span></div></td>
            <td>{{ r.name }}<TechnicalCodes :values="[r.code, r.operationId]" /></td>
            <td>
              <Toggle v-if="writable && !builtIn(r)" :model-value="r.active" @change="() => flip(r)" />
              <span v-else class="stamp" :class="r.active ? 'stamp--on' : ''">{{ r.active ? '启用' : '停用' }}</span>
            </td>
            <td style="text-align: right; white-space: nowrap">
              <button v-if="writable" class="btn btn--ghost btn--sm" @click="openEdit(r)">编辑</button>
              <button v-if="writable && !builtIn(r)" class="btn btn--danger-ghost btn--sm" @click="remove(r)">删除</button>
              <span v-else-if="builtIn(r)" class="stamp stamp--hot" :title="BUILT_IN_HINT">内置</span>
            </td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!filtered.length" glyph="口" text="没有匹配的 API 资源" hint="登记资源后即可与前端权限绑定" />
    </div>

    <Modal :open="editor.open" :title="editor.id ? '修改资源名' : '登记资源'" @close="editor.open = false">
      <div v-if="!editor.id" class="grid2">
        <div class="field">
          <label>所属应用 <b>*</b></label>
          <select v-model="editor.systemId" class="select">
            <option :value="0" disabled>选择应用</option>
            <option v-for="s in systems" :key="s.id" :value="s.id">{{ s.name }}</option>
          </select>
        </div>
        <div class="field">
          <label>方法 <b>*</b></label>
          <select v-model="editor.method" class="select">
            <option v-for="m in ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']" :key="m" :value="m">{{ m }}</option>
          </select>
        </div>
        <div class="field" style="grid-column: 1 / -1">
          <label>路径 <b>*</b></label>
          <input v-model.trim="editor.path" class="input mono" placeholder="如 /teachers/{teacherId}，不含查询参数" />
        </div>
        <div class="field">
          <label>后端权限码</label>
          <input v-model.trim="editor.code" class="input mono" placeholder="如 TC、CV，可留空" />
        </div>
        <div class="field">
          <label>operationId</label>
          <input v-model.trim="editor.operationId" class="input mono" placeholder="如 createTeacher，可留空" />
        </div>
      </div>
      <p v-if="!editor.id" class="notice notice--tip" style="margin: 0 0 14px">
        权限码随登录身份下发给接入应用，由它在后端强校验；operationId 供接入应用逐个接口询问能否调用。登记后方法、路径与这两项不能修改。
      </p>
      <div class="field">
        <label>名称 <b>*</b></label>
        <input v-model.trim="editor.name" class="input" placeholder="这个接口干什么用" />
      </div>
      <template #foot>
        <button class="btn" @click="editor.open = false">取消</button>
        <button
          class="btn btn--seal"
          :disabled="!editor.name || (!editor.id && (!editor.systemId || !editor.path))"
          @click="save"
        >
          保存
        </button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { permissionsApi, resourcesApi, systemsApi } from '@/api';
import type { PermissionView, ResourceView, SystemView } from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import { readPermissionBindings } from '@/utils/applicationScope';
import { showTechnical } from '@/stores/display';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import Toggle from '@/components/Toggle.vue';
import EmptyState from '@/components/EmptyState.vue';
import { confirmDanger } from '@/stores/confirm';
import { toast } from '@/stores/toast';
import { can } from '@/stores/session';
import { BUILT_IN_HINT, isBuiltInResource } from '@/utils/builtIn';

const systems = ref<SystemView[]>([]);
/** 登记、改名、启停、注销接口都要“维护 API 资源”按钮。 */
const writable = computed(() => can('rbac.resources.write'));
const list = ref<ResourceView[]>([]);
const keyword = ref('');
const filterSystemId = ref(0);
const bindingFilter = ref('all');
const bindingOptions = [{ id: 'all', name: '全部' }, { id: 'bound', name: '已绑定' }, { id: 'unbound', name: '未绑定' }];
const reverse = ref<Record<number, PermissionView[]>>({});
const bindingsReady = ref(false);
const editor = reactive({ open: false, id: 0, systemId: 0, method: 'GET', path: '', code: '', operationId: '', name: '' });

const filtered = computed(() => {
  const kw = keyword.value.toLowerCase();
  return list.value.filter(
    (r) =>
      (!filterSystemId.value || r.systemId === filterSystemId.value) &&
      (bindingFilter.value === 'all' || (bindingsReady.value && Boolean(reverse.value[r.id]?.length) === (bindingFilter.value === 'bound'))) &&
      (!kw ||
        r.path.toLowerCase().includes(kw) ||
        (showTechnical.value && `${r.code ?? ''} ${r.operationId ?? ''}`.toLowerCase().includes(kw)) ||
        r.name.toLowerCase().includes(kw)),
  );
});

function builtIn(r: ResourceView): boolean {
  return isBuiltInResource(systems.value.find((s) => s.id === r.systemId)?.code);
}

function systemName(id: number): string {
  return systems.value.find((s) => s.id === id)?.name ?? '应用';
}

function methodClass(m: string): string {
  return m === 'GET' ? 'chip--pine' : m === 'DELETE' ? 'chip--hot' : '';
}

async function reload(): Promise<void> {
  try {
    bindingsReady.value = false;
    const [catalog, permissions] = await Promise.all([resourcesApi.list(), permissionsApi.list()]);
    list.value = catalog;
    const bindings = await readPermissionBindings(permissions);
    const indexed: Record<number, PermissionView[]> = {};
    for (const permission of permissions) {
      for (const resource of bindings[permission.id] ?? []) (indexed[resource.id] ??= []).push(permission);
    }
    reverse.value = indexed;
    bindingsReady.value = true;
  } catch (e) {
    toast.fail(e);
  }
}

function openCreate(): void {
  editor.id = 0;
  editor.systemId = filterSystemId.value || systems.value[0]?.id || 0;
  editor.method = 'GET';
  editor.path = '';
  editor.code = '';
  editor.operationId = '';
  editor.name = '';
  editor.open = true;
}

function openEdit(r: ResourceView): void {
  editor.id = r.id;
  editor.name = r.name;
  editor.open = true;
}

async function save(): Promise<void> {
  try {
    if (editor.id) {
      await resourcesApi.update(editor.id, editor.name);
      toast.ok('资源已更新');
    } else {
      await resourcesApi.create({
        systemId: editor.systemId,
        name: editor.name,
        method: editor.method,
        path: editor.path,
        code: editor.code || null,
        operationId: editor.operationId || null,
      });
      toast.ok('资源已登记');
    }
    editor.open = false;
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

async function flip(r: ResourceView): Promise<void> {
  try {
    await resourcesApi.status(r.id, !r.active);
    toast.ok(r.active ? '已停用' : '已启用');
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

async function remove(r: ResourceView): Promise<void> {
  if (!(await confirmDanger('注销 API 资源', `注销「${r.method} ${r.path}」？仍绑定菜单或按钮时不能注销，需先解绑。`, '注销'))) return;
  try {
    await resourcesApi.remove(r.id);
    toast.ok('资源已注销');
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

onMounted(async () => {
  try {
    systems.value = await systemsApi.list();
  } catch (e) {
    toast.fail(e);
  }
  void reload();
});
</script>
