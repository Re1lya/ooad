<template>
  <div class="login">
    <aside class="login__brand">
      <span class="login__mark" aria-hidden="true">▦</span>
      <div><h1>统一权限治理中心</h1><p>集中管理应用、角色和资源的访问权限。</p></div>
      <div class="login__flow"><span>接入应用</span><span aria-hidden="true">→</span><span>角色授权</span><span aria-hidden="true">→</span><span>权限审计</span></div>
    </aside>
    <div class="login__card rise">
      <div class="login__masthead"><h2>登录系统</h2><p>使用工号或账号名登录。</p></div>
      <form @submit.prevent="submit">
        <div class="field">
          <label for="username">账号</label>
          <input
            id="username"
            v-model.trim="username"
            class="input mono"
            placeholder="工号或账号名"
            autocomplete="username"
            autofocus
          />
        </div>
        <div class="field">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="password"
            class="input"
            type="password"
            placeholder="登录密码"
            autocomplete="current-password"
          />
        </div>

        <p v-if="error" class="notice notice--err" style="margin: 0 0 14px">{{ error }}</p>

        <button class="btn btn--seal login__submit" type="submit" :disabled="busy || !canSubmit">
          {{ busy ? '正在登录…' : '登录系统' }}
        </button>
      </form>

</div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { session } from '@/stores/session';

const route = useRoute();
const router = useRouter();
const username = ref('');
const password = ref('');
const error = ref('');
const busy = ref(false);

const canSubmit = computed(() => username.value.length > 0 && password.value.length > 0);

async function submit(): Promise<void> {
  if (!canSubmit.value || busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    await session.login(username.value, password.value);
    router.replace((route.query.to as string) || '/overview');
  } catch (e) {
    error.value = e instanceof Error ? e.message : '登录失败，请检查账号密码';
  } finally {
    busy.value = false;
  }
}
</script>

<style scoped>
.login { min-height: 100svh; display: grid; grid-template-columns: minmax(0, 1.05fr) minmax(0, 1fr); background: #f6f8fa; }
.login__brand { display: flex; flex-direction: column; justify-content: center; gap: 28px; padding: clamp(30px, 7vw, 110px); color: #f8fafc; background: #11161d; border-left: 5px solid #14b8a6; }
.login__brand h1 { font-size: clamp(25px, 4vw, 51px); margin: 0; line-height: 1.25; letter-spacing: .015em; }
.login__brand p { color: #cbd5e1; font-size: 16px; }
.login__mark { display: grid; place-items: center; width: 54px; height: 54px; background: #0f766e; border-radius: 8px; font-size: 30px; }
.login__flow { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; color: #cbd5e1; }
.login__flow span:nth-child(odd) { padding: 7px 10px; border: 1px solid #334155; border-radius: 6px; }
.login__card { width: min(420px, calc(100% - 40px)); margin: auto; background: white; padding: clamp(22px, 4vw, 44px); border: 1px solid #e2e8f0; border-radius: 8px; }
.login__masthead { margin-bottom: 24px; }
.login__masthead h2 { font-size: 25px; margin: 0; }
.login__masthead p { color: #64748b; margin: 4px 0 0; }
.login__submit { width: 100%; justify-content: center; margin-top: 8px; }
@media(max-width: 760px) { .login { grid-template-columns: 1fr; align-content: start; } .login__brand { padding: 24px; gap: 12px; } .login__flow { display: none; } .login__card { margin: 24px auto; } }
</style>
