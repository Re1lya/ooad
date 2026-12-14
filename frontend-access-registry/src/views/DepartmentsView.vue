<template>
  <div>
    <PageHead title="部门" subtitle="组织层级：公司之下逐级建部门" seal="部">
      <template #actions>
        <button v-if="writable" class="btn btn--seal" @click="openCreate(null)">建一级部门</button>
      </template>
    </PageHead>

    <div class="split-workspace">
      <section class="panel" aria-label="部门树">
      <EmptyState v-if="!tree.length" glyph="立" text="还没有部门" hint="先建一级部门，再逐级往下立" />
      <ul v-else class="dept-tree">
        <DeptNode
          v-for="node in tree"
          :key="node.data.id"
          :node="node"
          :depth="0"
          :selected-id="selectedId"
          @pick="selectDepartment"
        />
      </ul>
      </section>
      <section class="panel department-detail" aria-label="部门详情">
        <template v-if="selected">
          <div class="row wrap">
            <div class="grow"><h2>{{ selected.name }}</h2><TechnicalCodes :values="[selected.code]" /></div>
            <button v-if="writable" class="btn btn--sm" @click="openCreate(selected)">新建子部门</button>
            <button v-if="writable" class="btn btn--sm" @click="openEdit(selected)">编辑</button>
            <button v-if="writable" class="btn btn--danger-ghost btn--sm" @click="remove(selected)">删除</button>
          </div>
          <h3>直接子部门</h3>
          <div v-if="children.length" class="row wrap">
            <button v-for="child in children" :key="child.id" class="btn btn--sm" @click="selectDepartment(child)">{{ child.name }}</button>
          </div>
          <p v-else class="muted small">没有子部门</p>
          <h3>直属成员</h3>
          <p v-if="!canVisit('/users')" class="muted small">查看成员需要用户管理权限。</p>
          <p v-else-if="loadingMembers" class="muted small" role="status">正在加载成员…</p>
          <p v-else-if="memberLoadFailed" class="muted small" role="status">成员加载失败。</p>
          <p v-else-if="!members.length" class="muted small">没有直属成员</p>
          <div v-else class="row wrap">
            <span v-for="member in members" :key="member.id" class="chip">{{ member.displayName }}</span>
          </div>
        </template>
        <EmptyState v-else glyph="部" text="选择一个部门查看详情" />
      </section>
    </div>

    <Modal :open="editor.open" :title="editor.id ? '修改部门' : '新建部门'" @close="editor.open = false">
      <div class="grid2">
        <div class="field">
          <label>部门名 <b>*</b></label>
          <input v-model.trim="editor.name" class="input" placeholder="同一上级下不能重名" />
        </div>
        <div class="field">
          <label>部门编码</label>
          <input
            v-model.trim="editor.code"
            class="input mono"
            :placeholder="editor.id ? '留空则保留原编码' : '留空按编号生成，如 D0012'"
          />
        </div>
      </div>
      <div class="field">
        <label>上级部门</label>
        <select v-model="editor.parentId" class="select">
          <option :value="null">无（一级部门）</option>
          <option v-for="d in flat" :key="d.data.id" :value="d.data.id" :disabled="d.data.id === editor.id">
            {{ '　'.repeat(d.depth) }}{{ d.data.name }}
          </option>
        </select>
      </div>
      <template #foot>
        <button class="btn" @click="editor.open = false">取消</button>
        <button class="btn btn--seal" :disabled="!editor.name" @click="save">保存</button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { computed, h, onMounted, reactive, ref, type PropType } from 'vue';
import { departmentsApi, usersApi } from '@/api';
import type { DepartmentView, UserView } from '@/api/types';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import EmptyState from '@/components/EmptyState.vue';
import { confirmDanger } from '@/stores/confirm';
import { toast } from '@/stores/toast';
import { can, canVisit } from '@/stores/session';
import { showTechnical } from '@/stores/display';
import TechnicalCodes from '@/components/TechnicalCodes.vue';

interface DeptNodeData {
  data: DepartmentView;
  children: DeptNodeData[];
}

/* 递归节点用渲染函数写，避免组件自引用声明的麻烦。 */
const DeptNode = (props: {
  node: DeptNodeData;
  depth: number;
  selectedId?: number;
  onPick: (d: DepartmentView) => void;
}) =>
  h('li', { class: 'dept-node' }, [
    h('button', {
      class: 'dept-row', type: 'button', 'aria-pressed': props.node.data.id === props.selectedId,
      style: { paddingLeft: `${props.depth * 20 + 12}px` }, onClick: () => props.onPick(props.node.data),
    }, [
      h('span', { class: 'dept-corner' }, props.depth ? '└' : '▣'),
      h('b', { class: 'dept-name' }, props.node.data.name),
      showTechnical.value && props.node.data.code ? h('span', { class: 'chip mono' }, props.node.data.code) : null,
      props.node.children.length ? h('span', { class: 'faint small' }, `下级 ${props.node.children.length}`) : null,

    ]),
    props.node.children.length
      ? h(
          'ul',
          { class: 'dept-tree' },
          props.node.children.map((c) =>
            h(DeptNode as never, {
              key: c.data.id,
              node: c,
              depth: props.depth + 1,
              selectedId: props.selectedId,
              onPick: props.onPick,
            }),
          ),
        )
      : null,
  ]);
DeptNode.props = {
  node: { type: Object as PropType<DeptNodeData>, required: true },
  depth: { type: Number, required: true },
  selectedId: Number,
  onPick: { type: Function as PropType<(d: DepartmentView) => void>, required: true },
};

const list = ref<DepartmentView[]>([]);
const selectedId = ref<number>();
const selected = computed(() => list.value.find(department => department.id === selectedId.value));
const children = computed(() => selected.value ? list.value.filter(department => department.parentId === selectedId.value) : []);
const directory = ref<UserView[]>([]);
const members = computed(() => directory.value.filter(user => user.departmentId === selectedId.value));
const loadingMembers = ref(false);
const memberLoadFailed = ref(false);

const editor = reactive({ open: false, id: 0, name: '', code: '', parentId: null as number | null });
/** 新建、修改、撤销部门都要“维护部门”按钮。 */
const writable = computed(() => can('rbac.departments.write'));

const tree = computed<DeptNodeData[]>(() => {
  const map = new Map<number, DeptNodeData>();
  list.value.forEach((d) => map.set(d.id, { data: d, children: [] }));
  const roots: DeptNodeData[] = [];
  for (const node of map.values()) {
    const parent = node.data.parentId != null ? map.get(node.data.parentId) : undefined;
    if (parent) parent.children.push(node);
    else roots.push(node);
  }
  return roots;
});

const flat = computed(() => {
  const out: { data: DepartmentView; depth: number }[] = [];
  const walk = (nodes: DeptNodeData[], depth: number): void => {
    for (const n of nodes) {
      out.push({ data: n.data, depth });
      walk(n.children, depth + 1);
    }
  };
  walk(tree.value, 0);
  return out;
});

function selectDepartment(department: DepartmentView): void {
  selectedId.value = department.id;
}

async function loadMembers(): Promise<void> {
  if (!canVisit('/users')) return;
  loadingMembers.value = true;
  try {
    const first = await usersApi.page(1, 100, '');
    const items = [...first.items];
    for (let page = 2; page <= Math.ceil(first.total / first.pageSize); page++) {
      items.push(...(await usersApi.page(page, first.pageSize, '')).items);
    }
    directory.value = items;
  } catch (error) {
    memberLoadFailed.value = true;
    toast.fail(error);
  } finally {
    loadingMembers.value = false;
  }
}

async function reload(): Promise<void> {
  try {
    list.value = await departmentsApi.list();
    if (!selected.value) selectedId.value = list.value[0]?.id;
  } catch (e) {
    toast.fail(e);
  }
}

function openCreate(parent: DepartmentView | null): void {
  editor.id = 0;
  editor.name = '';
  editor.code = '';
  editor.parentId = parent ? parent.id : null;
  editor.open = true;
}

function openEdit(d: DepartmentView): void {
  editor.id = d.id;
  editor.name = d.name;
  editor.code = d.code ?? '';
  editor.parentId = d.parentId;
  editor.open = true;
}

async function save(): Promise<void> {
  try {
    if (editor.id) {
      await departmentsApi.update(editor.id, { name: editor.name, parentId: editor.parentId, code: editor.code || null });
      toast.ok('部门已更新');
    } else {
      const created = await departmentsApi.create({ name: editor.name, parentId: editor.parentId, code: editor.code || null });
      selectedId.value = created.id;
      toast.ok('部门已创建');
    }
    editor.open = false;
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

async function remove(d: DepartmentView): Promise<void> {
  if (!(await confirmDanger('撤销部门', `撤销「${d.name}」？还有下设部门或成员时不能撤销，需先另行安置。`, '撤销'))) return;
  try {
    await departmentsApi.remove(d.id);
    toast.ok('部门已撤销');
    void reload();
  } catch (e) {
    toast.fail(e);
  }
}

onMounted(() => { void reload(); void loadMembers(); });
</script>

<style>
.dept-tree {
  list-style: none;
  margin: 0;
  padding: 0;
}

.dept-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-bottom: 1px solid var(--line);
}

.dept-row {
  width: 100%;
  border: 0;
  border-bottom: 1px solid var(--line);
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}

.dept-row:hover, .dept-row[aria-pressed='true'] { background: var(--paper-sunken); }
.department-detail { padding: 22px; }
.department-detail h2 { margin: 0; }
.department-detail h3 { margin: 24px 0 10px; font-size: 14px; }

.dept-corner {
  color: var(--line-strong);
  font-family: var(--font-mono);
  flex: none;
}

.dept-name {
  font-size: 14px;
}
</style>
