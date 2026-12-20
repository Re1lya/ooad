/** FR-13/FR-38、NFR-11：权限台账本身也由统一授权管理——侧栏菜单、写操作按钮按本人在 rbac 应用中的授权显示；内置对象不可停用或注销。 */
const { test } = require('node:test');
const s = require('./support.cjs');
const { assert } = s;

// 测试类型：等价类
test('FR-13 FR-38 NFR-11 侧栏菜单与写操作按钮随本人在 rbac 应用中的授权显示，请求带当前菜单', { skip: s.skip }, async () => {
  const admin = await s.token();
  const perms = await s.consolePermissions(admin);
  const tag = s.suffix();
  const role = await s.api(admin, '/api/roles', 'POST', { code: 'auditor-' + tag, name: '审计员' + tag, description: null });
  for (const code of ['rbac.users', 'rbac.effective', 'rbac.audit'])
    await s.api(admin, `/api/roles/${role.id}/permissions/${perms[code].id}`, 'PUT');
  const password = 'Auditor-2026!Demo';
  const user = await s.api(admin, '/api/users', 'POST', {
    username: 'ar-' + tag,
    displayName: '审计员' + tag,
    password,
    departmentId: null,
    personType: 'EMPLOYEE',
  });
  await s.api(admin, `/api/users/${user.id}/roles/${role.id}`, 'PUT');

  const browser = await s.launch();
  try {
    const { page, errors, traffic } = await s.open(browser);
    await s.login(page, user.username, password);
    assert.deepEqual(await s.navItems(page), ['工作台', '用户', '审计日志'], '侧栏列出每人都有的工作台和本人有权进入的菜单，权限来源已集成至用户页');
    assert.match(page.url(), /#\/overview/, '登录后进入工作台');
    await page.locator('.stat').first().waitFor();
    assert.deepEqual(await page.locator('.stat__label').allInnerTexts(), ['用户总数'], '工作台只显示本人管理菜单对应的全局统计');
    assert.equal(await page.getByText('纳管状态').count(), 0, '没有应用管理和角色管理时不显示纳管状态');
    await s.nav(page, '用户');
    await page.locator('.ledger tbody tr').first().waitFor();
    assert.equal(await page.getByRole('button', { name: '登记用户' }).count(), 0, '没有“维护用户”时不显示登记');
    assert.equal(await page.getByRole('button', { name: '全部启用' }).count(), 0, '没有“维护用户”时不显示批量启用');
    assert.equal(await page.getByRole('button', { name: '全部停用' }).count(), 0, '没有“维护用户”时不显示批量停用');
    assert.equal(await page.getByRole('button', { name: '编辑', exact: true }).count(), 0, '没有“维护用户”时不显示修改');
    assert.ok((await page.getByRole('button', { name: '权限来源', exact: true }).count()) > 0, '有“有效权限”时在用户行提供权限来源入口');

    // 直接输入没有权限的地址：回到工作台
    await page.goto(s.ui + '#/roles');
    await page.settle();
    assert.match(page.url(), /#\/overview/, '无权页面被转回工作台');

    // 每个接口请求都带当前路由名，供后端 logback 按菜单标记
    await s.nav(page, '审计日志');
    const auditCalls = traffic.requests.filter((r) => r.url.includes('/api/audit-logs'));
    assert.ok(auditCalls.length > 0 && auditCalls.every((r) => r.menu === 'audit'), 'X-Client-Menu 为当前菜单的路由名');

    // 补授“维护用户”按钮后重新登录：出现登记与修改
    await s.api(admin, `/api/roles/${role.id}/permissions/${perms['rbac.users.write'].id}`, 'PUT');
    await page.getByRole('button', { name: '退出登录' }).click();
    await s.login(page, user.username, password);
    await s.nav(page, '用户');
    await page.getByRole('button', { name: '登记用户' }).waitFor();
    assert.ok((await page.getByRole('button', { name: '编辑', exact: true }).count()) > 0, '有“维护用户”后可以修改');
    // 自己那一行没有停用与注销
    const self = s.row(page, user.username);
    await page.getByPlaceholder('搜登录账号…').fill(user.username);
    await page.getByRole('button', { name: '搜索', exact: true }).click();
    await page.settle();
    assert.equal(await self.getByRole('switch').count(), 0, '不能停用自己');
    assert.equal(await self.getByRole('button', { name: '删除' }).count(), 0, '不能注销自己');
    await s.shot(page, 'registry-console-limited');
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});

// 测试类型：异常
test('FR-38 内置应用、内置管理员角色、内置菜单按钮与管理接口只显示“内置”，不提供停用和注销', { skip: s.skip }, async () => {
  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);

    await s.nav(page, '接入应用');
    const app = s.row(page, '权限管理系统');
    await app.getByText('内置', { exact: true }).waitFor();
    assert.equal(await app.getByRole('switch').count(), 0, '内置应用不能停用');
    assert.equal(await app.getByRole('button', { name: '删除' }).count(), 0, '内置应用不能注销');

    await s.nav(page, '角色');
    const adminRole = s.row(page, '权限管理员');
    await adminRole.getByText('内置', { exact: true }).waitFor();
    assert.equal(await adminRole.getByRole('switch').count(), 0, '内置管理员角色不能停用');

    await s.nav(page, '前端权限');
    const menu = page.getByRole('button', { name: /^用户管理/ });
    await menu.click();
    const detail = page.getByRole('region', { name: 'API 权限映射' });
    await detail.getByText('内置', { exact: true }).waitFor();
    assert.equal(await detail.getByRole('button', { name: '停用', exact: true }).count(), 0, '内置菜单不能停用');
    await page.getByRole('button', { name: /^维护用户/ }).click();
    assert.equal(await detail.getByRole('button', { name: '新建下级权限' }).count(), 0, '按钮下不能再挂权限');

    await s.nav(page, 'API 资源');
    const resource = s.row(page, '/api/audit-logs');
    await resource.getByText('内置', { exact: true }).waitFor();
    assert.equal(await resource.getByRole('button', { name: '删除' }).count(), 0, '内置管理接口不能注销');
    await s.shot(page, 'registry-built-in');
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});

// 测试类型：权限边界
test('FR-38 仅读授权工作台的账号可以核对角色与应用覆盖', { skip: s.skip }, async () => {
  const admin = await s.token();
  const permissions = await s.consolePermissions(admin);
  const tag = s.suffix();
  const app = await s.api(admin, '/api/systems', 'POST', { code: 'hint-' + tag, name: '只读身份应用' + tag });
  const admission = await s.api(admin, '/api/roles', 'POST', { code: 'admission-' + tag, name: '只读准入身份' + tag, description: app.name + '准入' });
  const role = await s.api(admin, '/api/roles', 'POST', { code: 'grant-reader-' + tag, name: '授权查看员' + tag });
  const user = await s.api(admin, '/api/users', 'POST', {
    username: 'gr-' + tag, displayName: '授权查看员' + tag, password: 'ReadOnly-2026!Demo', personType: 'EMPLOYEE',
  });
  for (const code of ['rbac.users', 'rbac.grants'])
    await s.api(admin, `/api/roles/${role.id}/permissions/${permissions[code].id}`, 'PUT');
  await s.api(admin, `/api/users/${user.id}/roles/${role.id}`, 'PUT');
  const browser = await s.launch();
  try {
    const { page, traffic, errors } = await s.open(browser);
    const failures = [];
    page.on('response', response => { if (response.status() >= 400) failures.push(response.status()); });
    await s.login(page, user.username, 'ReadOnly-2026!Demo');
    assert.deepEqual(await s.navItems(page), ['工作台', '用户']);
    await s.nav(page, '用户');
    await page.getByPlaceholder('搜登录账号…').fill(user.username);
    await page.getByRole('button', { name: '搜索', exact: true }).click();
    await page.settle();
    await s.row(page, user.username).getByRole('button', { name: '授权', exact: true }).click();
    await page.settle();
    const dialog = page.getByRole('dialog');
    await dialog.getByText('2 项有效权限', { exact: false }).waitFor();
    await dialog.getByText('当前账号仅可查看授权。').waitFor();
    assert.equal(await dialog.getByRole('button', { name: '确认授权' }).count(), 0, '只读账号不显示确认授权按钮');
    const assigned = dialog.locator('.role-card--on', { hasText: role.name });
    assert.ok(await assigned.isDisabled(), '查看授权的账号不能修改分配');
    assert.ok(traffic.requests.some(request => request.menu === 'users' && request.url.endsWith('/permission-origins')));
    await dialog.getByRole('group', { name: '应用视角' }).getByRole('button', { name: app.name, exact: true }).click();
    await page.settle();
    assert.equal(await dialog.locator('.role-card', { hasText: admission.name }).count(), 1, '无继承目录权限时仍按说明显示基础身份');
    assert.equal(traffic.requests.filter(request => request.url.endsWith('/api/role-hierarchy')).length, 0);
    assert.deepEqual(failures, []);
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
