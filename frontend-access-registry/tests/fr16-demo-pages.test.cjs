/** FR-16 演示页面：等价类、边界值与异常浏览器验收测试。 */
const { test } = require('node:test');
const {
  s, assert, PASSWORD, inBrowser, toMine, newMember, appWithMenu, storedToken, myPermission, openPerson,
} = require('./traceability-helpers.cjs');

// 测试类型：等价类
test('FR-16 管理端各页列出经接口登记的对象，个人端看到本人权限的直接来源', { skip: s.skip }, async () => {
  const admin = await s.token();
  const tag = s.suffix();
  const { app, menu, resource } = await appWithMenu(admin, 'demo', '演示', tag);
  const role = await s.api(admin, '/api/roles', 'POST', { code: `demo-${tag}`, name: `演示角色${tag}`, description: null });
  const person = await newMember(admin, 'demo', tag);
  await s.api(admin, `/api/roles/${role.id}/permissions/${menu.id}`, 'PUT');
  await s.api(admin, `/api/users/${person.id}/roles/${role.id}`, 'PUT');

  await inBrowser(async ({ page }) => {
    await s.login(page, s.admin.username, s.admin.password);
    await page.locator('.stat').first().waitFor();
    assert.deepEqual(await page.locator('.stat__label').allInnerTexts(), ['用户总数', '角色', '启用角色', '接入应用']);
    await s.nav(page, '用户');
    await page.getByPlaceholder('搜登录账号…').fill(person.username);
    await page.getByRole('button', { name: '搜索', exact: true }).click();
    await page.settle();
    await s.row(page, person.username).getByText(role.name, { exact: true }).waitFor();
    await s.nav(page, '角色');
    await s.row(page, role.name).waitFor();
    await s.nav(page, '前端权限');
    await page.getByRole('button', { name: app.name, exact: true }).click();
    await page.getByRole('region', { name: '菜单与按钮' }).getByRole('button', { name: new RegExp(menu.name) }).waitFor();
    await s.nav(page, 'API 资源');
    await page.getByPlaceholder('搜索接口名称或路径…').fill(resource.path);
    await s.row(page, resource.path).getByText(resource.name).waitFor();
  });

  await inBrowser(async ({ page }) => {
    await s.login(page, person.username, PASSWORD);
    await toMine(page);
    const entry = myPermission(page, menu.name);
    await entry.waitFor();
    assert.match(await entry.innerText(), new RegExp(`直接\\s+角色「${role.name}」直接持有`));
  });
});

// 测试类型：边界值
test('FR-16 没有任何授权的人员只有工作台和个人中心：工作台显示本人概况和运行模式，不显示全局统计、不请求会被拒绝的接口，直接打开用户页被带回工作台', { skip: s.skip }, async () => {
  const admin = await s.token();
  const person = await newMember(admin, 'bare', s.suffix());

  await inBrowser(async ({ page }) => {
    const refused = [];
    page.on('response', (response) => { if (response.status() >= 400) refused.push(`${response.status()} ${response.url()}`); });
    await s.login(page, person.username, PASSWORD);
    await page.locator('.topbar__crumb', { hasText: '工作台' }).waitFor();
    assert.deepEqual(await s.navItems(page), ['工作台']);
    const summary = page.getByRole('region', { name: '我的概况' });
    await summary.getByText('有效权限 0 项，涉及 0 个应用；可进入 0 个管理页面。').waitFor();
    await summary.getByText(/^运行模式：/).waitFor();
    assert.equal(await page.locator('.stat').count(), 0, '没有管理菜单时不显示全局统计');

    await page.evaluate(() => { window.location.hash = '#/users'; });
    await page.waitForURL(/#\/overview$/);
    assert.equal(await page.getByPlaceholder('搜登录账号…').count(), 0);

    await toMine(page);
    const mine = page.locator('.panel', { hasText: '我的有效权限' });
    await mine.getByText('你目前没有任何权限').waitFor();
    assert.equal((await mine.locator('.panel__head .chip').innerText()).trim(), '0 项');
    assert.deepEqual(refused, [], '工作台只请求本人可用的接口');
  });
});

// 测试类型：异常
test('FR-16 个人中心改密时原密码错误：提示原因并保留会话、密码不变；原密码正确时改密成功并须用新密码重新登录', { skip: s.skip }, async () => {
  const admin = await s.token();
  const person = await newMember(admin, 'pwd', s.suffix());
  const next = 'Member-2026!Next';
  const login = (password) => s.call('', '/api/auth/login', 'POST', { username: person.username, password });

  await inBrowser(async ({ page }) => {
    await s.login(page, person.username, PASSWORD);
    await toMine(page);
    const form = page.locator('.panel', { hasText: '修改密码' });
    const change = async (current) => {
      await form.locator('input[autocomplete="current-password"]').fill(current);
      await form.locator('input[autocomplete="new-password"]').nth(0).fill(next);
      await form.locator('input[autocomplete="new-password"]').nth(1).fill(next);
      await form.getByRole('button', { name: '改密', exact: true }).click();
      await page.settle();
    };

    await change('Wrong-2026!Pass');
    await page.locator('.toast--err', { hasText: '原密码错误' }).waitFor();
    assert.match(page.url(), /#\/mine$/, '仍在个人中心');
    assert.ok(await storedToken(page), '原密码错误不退出登录');
    assert.equal((await login(PASSWORD)).status, 200, '密码没有改');

    await change(PASSWORD);
    await page.waitForURL(/#\/login/);
    await page.locator('.toast--ok', { hasText: '密码已改' }).waitFor();
    assert.equal(await storedToken(page), null);
  });
  assert.equal((await login(PASSWORD)).status, 401, '旧密码不能再登录');
  assert.equal((await login(next)).status, 200, '新密码可以登录');
});
