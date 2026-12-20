/** FR-21 前端任务闭环：等价类、边界值与异常浏览器验收测试。 */
const { test } = require('node:test');
const {
  s, assert, PASSWORD, inBrowser, toMine, newMember, appWithMenu, storedToken, myPermission, openPerson,
} = require('./traceability-helpers.cjs');

// 测试类型：等价类
test('FR-21 在台账界面给角色配菜单、把菜单绑定接口、给人员授角色，人员登录后在个人中心看到该权限', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const { app, menu, resource } = await appWithMenu(admin, 'loop', '闭环', tag);
  const role = await s.api(admin, '/api/roles', 'POST', { code: `loop-${tag}`, name: `闭环角色${tag}`, description: null });
  const person = await newMember(admin, 'loop', tag);

  await inBrowser(async ({ page }) => {
    await s.login(page, s.admin.username, s.admin.password);

    // 角色—权限
    await s.nav(page, '角色');
    await s.row(page, role.name).getByRole('button', { name: '分配权限', exact: true }).click();
    await page.settle();
    const grants = page.getByRole('dialog', { name: `为「${role.name}」配权限` });
    await grants.locator('select').selectOption(String(app.id));
    const node = grants.locator('.grant-row', { hasText: menu.name });
    await node.getByText('未授予', { exact: true }).click();
    await node.getByText('已授予', { exact: true }).waitFor();
    assert.deepEqual((await s.api(admin, `/api/roles/${role.id}/permissions`)).map((p) => p.id), [menu.id]);
    await grants.getByRole('button', { name: '完成', exact: true }).click();

    // 前端权限—接口
    await s.nav(page, '前端权限');
    await page.getByRole('button', { name: app.name, exact: true }).click();
    await page.getByRole('region', { name: '菜单与按钮' }).getByRole('button', { name: new RegExp(menu.name) }).click();
    const mapping = page.getByRole('region', { name: 'API 权限映射' });
    await mapping.getByRole('searchbox', { name: '搜索同应用接口' }).fill(resource.path);
    await mapping.getByRole('button', { name: '绑定接口', exact: true }).click();
    await mapping.getByRole('button', { name: '解绑', exact: true }).waitFor();
    assert.deepEqual((await s.api(admin, `/api/permissions/${menu.id}/resources`)).map((r) => r.id), [resource.id]);

    // 用户—角色
    await s.nav(page, '用户');
    const dialog = await openPerson(page, person.username);
    await dialog.getByRole('button', { name: '用户授权', exact: true }).click();
    await page.settle();
    await dialog.locator('.role-card', { hasText: role.name }).click();
    await dialog.getByRole('button', { name: '确认授权', exact: true }).click();
    await page.settle();
    await dialog.locator('.role-card--on', { hasText: role.name }).waitFor();
    assert.deepEqual((await s.api(admin, `/api/users/${person.id}/roles`)).map((r) => r.id), [role.id]);
  });

  await inBrowser(async ({ page }) => {
    await s.login(page, person.username, PASSWORD);
    await toMine(page);
    const entry = myPermission(page, menu.name);
    await entry.waitFor();
    assert.match(await entry.innerText(), new RegExp(`角色「${role.name}」直接持有`));
  });
});

// 测试类型：边界值
test('FR-21 继承图谱：继承方只经一条继承边获得权限，解除这条边后继承获得从 1 项变为 0 项', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const { app, menu } = await appWithMenu(admin, 'edge', '边界', tag);
  const source = await s.api(admin, '/api/roles', 'POST', { code: `edge-src-${tag}`, name: `来源角色${tag}`, description: null });
  const heir = await s.api(admin, '/api/roles', 'POST', { code: `edge-heir-${tag}`, name: `继承角色${tag}`, description: null });
  await s.api(admin, `/api/roles/${source.id}/permissions/${menu.id}`, 'PUT');
  await s.api(admin, `/api/roles/${heir.id}/inherits/${source.id}`, 'PUT');

  await inBrowser(async ({ page }) => {
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '继承图谱');
    await page.getByRole('group', { name: '应用视角' }).getByRole('button', { name: app.name, exact: true }).click();
    await page.getByRole('group', { name: '角色继承关系图' }).getByRole('button', { name: heir.name, exact: true }).click();
    const panel = page.getByRole('region', { name: '角色权限透视' });
    await panel.getByRole('heading', { name: heir.name, exact: true }).waitFor();
    await panel.getByRole('heading', { name: '继承获得 1', exact: true }).waitFor();
    await panel.getByRole('heading', { name: '直接持有 0', exact: true }).waitFor();
    assert.match(await panel.locator('li', { hasText: menu.name }).innerText(), new RegExp(`来自 ${source.name}`));

    await panel.locator('li', { hasText: source.name }).getByRole('button', { name: '解除', exact: true }).click();
    await s.answer(page, true, '解除');
    await panel.getByText('暂无下级权限来源').waitFor();
    await panel.getByRole('heading', { name: '继承获得 0', exact: true }).waitFor();
  });
  const edges = await s.api(admin, '/api/role-hierarchy');
  assert.equal(edges.filter((e) => e.seniorRoleId === heir.id).length, 0);
});

// 测试类型：异常
test('FR-21 继承图谱建立成环的继承：真实接口拒绝，界面提示原因且不写继承边', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const senior = await s.api(admin, '/api/roles', 'POST', { code: `ring-top-${tag}`, name: `上级角色${tag}`, description: null });
  const junior = await s.api(admin, '/api/roles', 'POST', { code: `ring-low-${tag}`, name: `下级角色${tag}`, description: null });
  await s.api(admin, `/api/roles/${senior.id}/inherits/${junior.id}`, 'PUT');

  await inBrowser(async ({ page }) => {
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '继承图谱');
    await page.getByRole('button', { name: '新建继承关系', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: '新建继承关系' });
    await dialog.locator('select').nth(0).selectOption({ label: junior.name });
    await dialog.locator('select').nth(1).selectOption({ label: senior.name });
    await dialog.getByRole('button', { name: '确认建立', exact: true }).click();
    await page.locator('.toast--err', { hasText: '该关系会形成循环继承' }).waitFor();
    assert.ok(await dialog.isVisible(), '失败后对话框仍开着，可以改选');
  });
  const edges = await s.api(admin, '/api/role-hierarchy');
  const touched = edges.filter((e) => [senior.id, junior.id].includes(e.seniorRoleId));
  assert.deepEqual(touched.map((e) => [e.seniorRoleId, e.inheritedRoleId]), [[senior.id, junior.id]]);
});
