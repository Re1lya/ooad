/** TASK-04：验证基础准入身份、目录菜单语义及长列表的来源可读性。 */
const { test } = require('node:test');
const s = require('./support.cjs');

async function openUserModal(page, username, actionName) {
  await page.getByPlaceholder('搜登录账号…').fill(username);
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await page.settle();
  await s.row(page, username).getByRole('button', { name: actionName, exact: true }).click();
  await page.settle();
  return page.getByRole('dialog');
}

// 测试类型：等价类
test('FR-10 FR-17 基础身份按应用可见、可授权，并沿多层继承推导归属', { skip: s.skip }, async () => {
  const admin = await s.token();
  const app = await s.api(admin, '/api/systems', 'POST', { code: 'course-project-management', name: '课程项目管理系统' });
  const permission = await s.api(admin, '/api/permissions', 'POST', { systemId: app.id, code: 'course-menu', name: '课程管理', type: 'MENU' });
  const role = async (code, name, description = null) => s.api(admin, '/api/roles', 'POST', { code, name, description });
  const teacher = await role('teacher', '教师');
  const student = await role('student', '学生');
  const observer = await role('course-observer', '课程督导');
  const manager = await role('course-admin', '课程管理员');
  const intermediate = await role('opaque-intermediate', '链中间身份');
  const base = await role('opaque-base', '链底层身份');
  const described = await role('external-member', '说明关联身份', '课程系统准入身份');
  const unrelated = await role('unrelated-empty', '无归属角色');
  await s.api(admin, `/api/roles/${observer.id}/permissions/${permission.id}`, 'PUT');
  await s.api(admin, `/api/roles/${manager.id}/inherits/${observer.id}`, 'PUT');
  await s.api(admin, `/api/roles/${observer.id}/inherits/${teacher.id}`, 'PUT');
  await s.api(admin, `/api/roles/${observer.id}/inherits/${intermediate.id}`, 'PUT');
  await s.api(admin, `/api/roles/${intermediate.id}/inherits/${base.id}`, 'PUT');
  const member = await s.api(admin, '/api/users', 'POST', { username: 'admission-member', displayName: '准入身份成员', password: 'Member-2026!Demo', personType: 'EMPLOYEE' });
  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '用户');
    const dialog = await openUserModal(page, member.username, '授权');
    await dialog.getByRole('group', { name: '应用视角' }).getByRole('button', { name: app.name, exact: true }).click();
    await page.settle();
    for (const item of [teacher, student, observer, manager, intermediate, base, described]) {
      s.assert.equal(await dialog.locator('.role-card', { hasText: item.name }).count(), 1, `${item.name} 应出现在应用授权视角`);
    }
    s.assert.equal(await dialog.locator('.role-card', { hasText: unrelated.name }).count(), 0);
    for (const item of [teacher, student]) {
      await dialog.locator('.role-card', { hasText: item.name }).click();
    }
    await dialog.getByRole('button', { name: '确认授权', exact: true }).click();
    await page.settle();
    s.assert.deepEqual((await s.api(admin, `/api/users/${member.id}/roles`)).map(r => r.id).sort((a,b)=>a-b), [teacher.id, student.id]);
    const summary = dialog.locator('.grant-summary');
    s.assert.equal(await summary.count(), 1, '授权摘要使用信息样式');
    await dialog.getByLabel('关闭').click();
    await dialog.waitFor({ state: 'detached' });
    await s.nav(page, '继承图谱');
    await page.getByRole('group', { name: '应用视角' }).getByRole('button', { name: app.name, exact: true }).click();
    await page.settle();
    const graph = page.getByRole('group', { name: '角色继承关系图' });
    for (const item of [teacher, student, base]) {
      s.assert.match(await graph.getByRole('button', { name: item.name, exact: true }).textContent(), /基础身份角色/);
    }
    s.assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

// 测试类型：边界值
test('FR-12 目录菜单无直接接口保持中性，未绑定的按钮和叶子菜单给出提示', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const app = await s.api(admin, '/api/systems', 'POST', { code: 'directory-' + tag, name: '目录语义应用' + tag });
  const directory = await s.api(admin, '/api/permissions', 'POST', { systemId: app.id, code: 'dir', name: '学期目录', type: 'MENU' });
  await s.api(admin, '/api/permissions', 'POST', { systemId: app.id, code: 'child', name: '创建学期', type: 'BUTTON', parentId: directory.id });
  await s.api(admin, '/api/permissions', 'POST', { systemId: app.id, code: 'leaf', name: '独立入口', type: 'MENU' });
  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '前端权限');
    await page.getByRole('group', { name: '应用视角' }).getByRole('button', { name: app.name, exact: true }).click();
    await page.settle();
    const directoryRow = page.locator('.perm-row', { hasText: '学期目录' });
    s.assert.match(await directoryRow.innerText(), /目录菜单 · 1 项子权限/);
    s.assert.equal(await directoryRow.locator('.status-warn').count(), 0);
    for (const label of ['创建学期', '独立入口']) {
      s.assert.equal(await page.locator('.perm-row', { hasText: label }).locator('.status-warn', { hasText: '未关联接口' }).count(), 1);
    }
    s.assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

// 测试类型：边界值
test('FR-19 用户详情弹窗长列表可滚动查看，继承路径使用靛青色且窄屏不溢出', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const app = await s.api(admin, '/api/systems', 'POST', { code: 'sticky-' + tag, name: '滚动验收应用' + tag });
  const base = await s.api(admin, '/api/roles', 'POST', { code: 'source-' + tag, name: '来源身份' + tag });
  const senior = await s.api(admin, '/api/roles', 'POST', { code: 'senior-' + tag, name: '继承身份' + tag });
  for (let i=0; i<18; i++) {
    const permission = await s.api(admin, '/api/permissions', 'POST', { systemId: app.id, code: 'scroll-' + i, name: '滚动权限' + i, type: 'MENU' });
    await s.api(admin, `/api/roles/${base.id}/permissions/${permission.id}`, 'PUT');
  }
  await s.api(admin, `/api/roles/${senior.id}/inherits/${base.id}`, 'PUT');
  const member = await s.api(admin, '/api/users', 'POST', { username: 'scroll-' + tag, displayName: '滚动成员' + tag, password: 'Member-2026!Demo', personType: 'EMPLOYEE' });
  await s.api(admin, `/api/users/${member.id}/roles/${senior.id}`, 'PUT');
  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await page.setViewportSize({ width: 1440, height: 900 });
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '用户');
    const dialog = await openUserModal(page, member.username, '权限来源');
    await dialog.locator('.trace').last().scrollIntoViewIfNeeded();
    s.assert.equal(await dialog.locator('.trace', { hasText: '滚动权限17' }).count(), 1, '长列表滚动到底部可见全部有效权限');
    const colors = await dialog.locator('.trace__path').first().evaluate(el => ({
      color: getComputedStyle(el).color,
      background: getComputedStyle(el).backgroundColor,
    }));
    s.assert.deepEqual(colors, { color: 'rgb(55, 48, 163)', background: 'rgb(224, 231, 255)' });
    await dialog.getByRole('button', { name: '用户授权', exact: true }).click();
    await page.settle();
    await dialog.locator('.role-card', { hasText: senior.name }).scrollIntoViewIfNeeded();
    s.assert.equal(await dialog.locator('.role-card--on', { hasText: senior.name }).count(), 1);
    await page.setViewportSize({ width: 390, height: 844 });
    const fitsViewport = await dialog.evaluate(el => el.getBoundingClientRect().width <= window.innerWidth);
    s.assert.ok(fitsViewport, '窄屏下用户详情弹窗不超出视口宽度');
    s.assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
