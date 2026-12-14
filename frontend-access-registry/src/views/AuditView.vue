<template>
  <div>
    <PageHead title="审计日志" subtitle="权限系统自己的继承变更，以及各接入应用报上来的操作记录" seal="察">
      <template #actions>
        <input v-model.trim="target" class="input" style="width: 200px" placeholder="搜操作目标…" @keyup.enter="reload(1)" />
        <button class="btn" @click="reload(1)">搜索</button>
      </template>
    </PageHead>

    <AppScope v-model="applicationId" :systems="systems" @update:model-value="reload(1)" />
    <div class="panel">
      <table class="ledger">
        <thead>
          <tr>
            <th>时间</th>
            <th>来源</th>
            <th>操作人</th>
            <th>类型</th>
            <th>对象</th>
            <th>目标</th>
            <th style="width: 80px; text-align: right">明细</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="a in page.items" :key="a.id">
            <td class="num muted">{{ fmtTime(a.at) }}</td>
            <td><span class="chip">{{ applicationName(a.systemCode) }}</span><TechnicalCodes :values="[a.systemCode]" /></td>
            <td>
              <b>{{ a.actor?.name ?? '系统' }}</b>
              <span v-if="a.actor?.deleted" class="faint small">（已注销）</span>
              <div class="faint small">{{ a.actor?.roles.join('、') || '—' }}</div>
            </td>
            <td><span class="chip" :title="a.type">{{ auditTypeText(a.type) }}</span></td>
            <td class="muted small">{{ objectTypeText(a.objectType) }}</td>
            <td class="small">{{ a.target ?? '—' }}</td>
            <td style="text-align: right">
              <button class="btn btn--ghost btn--sm" @click="detail = a">查看详情</button>
            </td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!page.items.length" glyph="察" text="没有审计记录" hint="接入应用报上来的操作会记在这里" />
      <Pager :page="page.page" :page-size="page.pageSize" :total="page.total" @change="reload" />
    </div>

    <Modal :open="!!detail" title="操作明细" wide @close="detail = null">
      <template v-if="detail">
        <div class="detail-meta small muted mb16">
          <span class="chip">{{ applicationName(detail.systemCode) }}</span>
          {{ fmtTime(detail.at) }} · {{ detail.actor?.name ?? '系统' }} · {{ auditTypeText(detail.type) }} · {{ detail.target ?? '—' }}
        </div>
        <div class="diff-grid">
          <div>
            <div class="diff-label">改动前</div>
            <pre class="diff mono">{{ pretty(detail.before) }}</pre>
          </div>
          <div>
            <div class="diff-label">改动后</div>
            <pre class="diff mono">{{ pretty(detail.after) }}</pre>
          </div>
        </div>
      </template>
      <template #foot>
        <button class="btn" @click="detail = null">关闭</button>
      </template>
    </Modal>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { auditApi, systemsApi } from '@/api';
import type { AuditEntry, AuditPage, SystemView } from '@/api/types';
import AppScope from '@/components/AppScope.vue';
import TechnicalCodes from '@/components/TechnicalCodes.vue';
import PageHead from '@/components/PageHead.vue';
import Modal from '@/components/Modal.vue';
import Pager from '@/components/Pager.vue';
import EmptyState from '@/components/EmptyState.vue';
import { toast } from '@/stores/toast';
import { SELF_SYSTEM } from '@/stores/session';
import { auditTypeText, objectTypeText } from '@/utils/labels';

const page = ref<AuditPage>({ page: 1, pageSize: 20, total: 0, items: [] });
const systems = ref<SystemView[]>([]);
const applicationId = ref(0);
let currentRequest = 0;
const target = ref('');
const detail = ref<AuditEntry | null>(null);

function fmtTime(at: string): string {
  return at ? at.replace('T', ' ').slice(0, 19) : '—';
}

function pretty(obj: Record<string, unknown> | null): string {
  return obj ? JSON.stringify(obj, null, 2) : '（无）';
}

function applicationName(code: string): string {
  return systems.value.find(app => app.code === code)?.name ?? (code === SELF_SYSTEM ? '权限管理系统' : '接入应用');
}

async function reload(toPage = page.value.page): Promise<void> {
  const requestId = ++currentRequest;
  const app = systems.value.find(system => system.id === applicationId.value);
  const filters = { target: target.value || undefined };
  const pageSize = page.value.pageSize;
  try {
    let next: AuditPage;
    if (app || systems.value.length <= 1) {
      next = await auditApi.page({ ...filters, system: app?.code ?? systems.value[0]?.code ?? SELF_SYSTEM, page: toPage, pageSize });
    } else {
      const limit = toPage * pageSize;
      const sources = await Promise.all(systems.value.map(async system => {
        const batchSize = Math.min(100, limit);
        const first = await auditApi.page({ ...filters, system: system.code, page: 1, pageSize: batchSize });
        const items = [...first.items];
        for (let offset = 2; offset <= Math.ceil(Math.min(first.total, limit) / batchSize); offset++) {
          if (requestId !== currentRequest) break;
          items.push(...(await auditApi.page({ ...filters, system: system.code, page: offset, pageSize: batchSize })).items);
        }
        return { items, total: first.total };
      }));
      const items = sources.flatMap(source => source.items);
      items.sort((left, right) => Date.parse(right.at) - Date.parse(left.at) || right.id - left.id);
      next = { page: toPage, pageSize, total: sources.reduce((sum, source) => sum + source.total, 0), items: items.slice(limit - pageSize, limit) };
    }
    if (requestId === currentRequest) page.value = next;
  } catch (error) {
    if (requestId === currentRequest) toast.fail(error);
  }
}

onMounted(async () => {
  try {
    systems.value = await systemsApi.list();
    applicationId.value = systems.value.find(system => system.code === SELF_SYSTEM)?.id ?? 0;
  } catch (error) {
    toast.fail(error);
  }
  await reload(1);
});
</script>

<style scoped>
.diff-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

@media (max-width: 700px) {
  .diff-grid {
    grid-template-columns: 1fr;
  }
}

.diff-label {
  font-size: 12.5px;
  color: var(--ink-faint);
  margin-bottom: 6px;
}

.diff {
  margin: 0;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--paper-sunken);
  font-size: 12px;
  line-height: 1.5;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
