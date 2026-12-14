/** FR-16、FR-21、FR-22：用单独的浏览器测试对应独立验收行为。 */
const { test } = require('node:test');
const s = require('./support.cjs');
const { assert } = s;

/** 在每个用例里独立登录，避免用上一个用例的页面或会话充当夹具。 */
async function pageFor(t, options = {}) {
  const browser = await s.launch();
  t.after(() => browser.close());
  return browser.newPage(options);
}

/** 通过同一个真实后端准备管理员会话和已登记的导航。 */
async function administrator(page) {
  const bearer = await s.token();
  await s.ensureConsole(bearer);
  await s.login(page, s.admin.username, s.admin.password);
  await page.getByRole('navigation', { name: '主导航' }).waitFor();
  return bearer;
}

// 测试类型：等价类
test('FR-16 管理员打开用户、角色与资源管理页面', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  await administrator(page);
  for (const label of ['用户管理', '角色管理', 'API 资源']) await s.nav(page, label);
});

// 测试类型：边界值
test('FR-16 无授权人员的个人页显示无有效权限', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  const bearer = await s.token();
  const username = `empty-${Date.now().toString(36)}`;
  const password = 'Member-2026!Empty';
  await s.api(bearer, '/api/users', 'POST', { username, displayName: '无授权人员', password });
  await s.login(page, username, password);
  await s.nav(page, '我的权限');
  await page.getByRole('heading', { name: '暂无有效权限' }).waitFor();
});

// 测试类型：异常
test('FR-16 普通用户从侧栏无法进入用户管理', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  const bearer = await s.token();
  const username = `personal-${Date.now().toString(36)}`;
  const password = 'Member-2026!Personal';
  await s.api(bearer, '/api/users', 'POST', { username, displayName: '普通人员', password });
  await s.login(page, username, password);
  await page.getByRole('link', { name: /我的权限/ }).waitFor();
  assert.equal(await page.getByRole('link', { name: /用户管理/ }).count(), 0);
});

// 测试类型：边界值
test('FR-21 授权工作台显示继承权限且不能直接取消该行', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  const bearer = await s.token();
  const suffix = Date.now().toString(36);
  const app = await s.api(bearer, '/api/systems', 'POST', { code: `trace${suffix}`, name: `追踪应用${suffix}` });
  const menu = await s.api(bearer, '/api/permissions', 'POST', { systemId: app.id, code: `trace-menu-${suffix}`, name: `界限菜单${suffix}`, type: 'MENU', menuPath: '/trace' });
  const baseRole = await s.api(bearer, '/api/roles', 'POST', { code: `base_${suffix}`, name: `基础${suffix}` });
  const senior = await s.api(bearer, '/api/roles', 'POST', { code: `senior_${suffix}`, name: `主管${suffix}` });
  await s.api(bearer, `/api/roles/${baseRole.id}/permissions/${menu.id}`, 'PUT');
  await s.api(bearer, `/api/roles/${senior.id}/inherits/${baseRole.id}`, 'PUT');
  await administrator(page);
  await s.nav(page, '授权工作台');
  await page.getByRole('list', { name: '角色' }).getByRole('button', { name: new RegExp(`^主管${suffix}`) }).click();
  await page.getByRole('group', { name: '应用' }).getByRole('button', { name: `追踪应用${suffix}` }).click();
  const inherited = page.locator('.prow').filter({ hasText: `界限菜单${suffix}` });
  await inherited.waitFor();
  assert.equal(await inherited.getByRole('checkbox').count(), 0);
});

// 测试类型：异常
test('FR-21 真实 API 拒绝成环，界面显示冲突且不写继承边', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  const bearer = await administrator(page);
  const suffix = Date.now().toString(36);
  const senior = await s.api(bearer, '/api/roles', 'POST', { code: `top_${suffix}`, name: `较高${suffix}` });
  const junior = await s.api(bearer, '/api/roles', 'POST', { code: `bottom_${suffix}`, name: `较低${suffix}` });
  await s.api(bearer, `/api/roles/${senior.id}/inherits/${junior.id}`, 'PUT');
  await s.nav(page, '角色继承');
  await page.getByRole('group', { name: '角色层级图' }).getByRole('button', { name: `较低${suffix}`, exact: true }).click();
  await page.getByLabel('被继承角色', { exact: true }).selectOption(String(senior.id));
  await page.getByRole('button', { name: '建立继承', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: '确认建立', exact: true }).click();
  await page.getByRole('alert').filter({ hasText: '循环继承' }).waitFor();
  const edges = await s.api(bearer, '/api/role-hierarchy');
  assert.equal(edges.filter((edge) => edge.seniorRoleId === junior.id).length, 0);
});

// 测试类型：边界值
test('FR-22 窄屏仍可导航且无水平溢出', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  await administrator(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole('button', { name: '打开导航' }).click();
  await s.nav(page, '用户管理');
  assert.ok(await s.noOverflow(page));
});

// 测试类型：异常
test('FR-22 错误密码有提示且不会建立浏览器会话', { skip: s.skip }, async (t) => {
  const page = await pageFor(t);
  await s.login(page, s.admin.username, 'wrong-password');
  await page.locator('.inline-error').waitFor();
  assert.equal(await page.getByRole('navigation').count(), 0);
  assert.equal(await page.evaluate(() => sessionStorage.getItem('permission-token')), null);
});
