/** FR-10/FR-17/FR-19：在“用户授权”给人盖角色，到“权限来源”按人员看到直接与继承权限及继承路径。 */
const { test } = require('node:test');
const s = require('./support.cjs');
const { assert } = s;

// 测试类型：等价类
test('FR-10 FR-17 FR-19 用户授权盖印后，按人员查看有效权限的来源与继承路径', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const app = await s.api(admin, '/api/systems', 'POST', { code: 'eff-' + tag, name: '来源验收应用' + tag, baseUrl: null });
  const menu = await s.api(admin, '/api/permissions', 'POST', {
    systemId: app.id, code: 'em' + tag, name: '业务台' + tag, type: 'MENU', menuPath: '/work', parentId: null,
  });
  const button = await s.api(admin, '/api/permissions', 'POST', {
    systemId: app.id, code: 'eb' + tag, name: '查看清单' + tag, type: 'BUTTON', menuPath: null, parentId: menu.id,
  });
  const specialist = await s.api(admin, '/api/roles', 'POST', { code: 'spec-' + tag, name: '专员' + tag, description: null });
  const manager = await s.api(admin, '/api/roles', 'POST', { code: 'mgr-' + tag, name: '负责人' + tag, description: null });
  await s.api(admin, `/api/roles/${specialist.id}/permissions/${button.id}`, 'PUT');
  await s.api(admin, `/api/roles/${manager.id}/permissions/${menu.id}`, 'PUT');
  await s.api(admin, `/api/roles/${manager.id}/inherits/${specialist.id}`, 'PUT');
  const member = await s.api(admin, '/api/users', 'POST', {
    username: 'mem-' + tag, displayName: '成员' + tag, password: 'Member-2026!Demo', departmentId: null, personType: 'EMPLOYEE',
  });

  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '用户');
    await page.getByPlaceholder('搜登录账号…').fill(member.username);
    await page.getByRole('button', { name: '搜索', exact: true }).click();
    await page.settle();

    // 点击人员查看详细信息弹窗，再切到用户授权页签勾选并确认授权
    await s.row(page, member.username).getByRole('button', { name: member.username, exact: true }).click();
    await page.settle();
    const dialog = page.getByRole('dialog');
    await dialog.getByText('暂未分配角色').waitFor();

    await dialog.getByRole('button', { name: '用户授权', exact: true }).click();
    await page.settle();
    const seal = dialog.locator('.role-card', { hasText: '负责人' + tag });
    await seal.click();
    await dialog.getByText('待保存变更：授予 1 个，收回 0 个').waitFor();
    assert.deepEqual(await s.api(admin, `/api/users/${member.id}/roles`), [], '点击确认授权前不直接落库');
    await dialog.getByRole('button', { name: '确认授权', exact: true }).click();
    await page.settle();
    await dialog.locator('.role-card--on', { hasText: '负责人' + tag }).waitFor();
    const roles = await s.api(admin, `/api/users/${member.id}/roles`);
    assert.deepEqual(roles.map((r) => r.id), [manager.id], '确认授权后授予生效');

    await dialog.getByRole('button', { name: '权限来源', exact: true }).click();
    await page.settle();
    const direct = dialog.locator('.trace', { hasText: '业务台' + tag });
    const inherited = dialog.locator('.trace', { hasText: '查看清单' + tag });
    await inherited.waitFor();
    assert.match(await direct.innerText(), /直接/);
    assert.match(await inherited.innerText(), /继承/);
    assert.match(
      await inherited.locator('.trace__path').innerText(),
      new RegExp(`负责人${tag}\\s*→\\s*专员${tag}`),
      '继承路径写角色名',
    );
    assert.match(await inherited.innerText(), new RegExp(app.name), '标出所属应用');
    await s.shot(page, 'registry-effective-person');
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
