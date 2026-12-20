/**
 * FR-16 演示页面、FR-21 前端任务闭环、FR-22 交互可用性：每条需求各有等价类、边界值、异常三个独立用例。
 * 每个用例独立登录，用带随机后缀的合成数据，读写都经真实后端接口。
 */
const { test } = require('node:test');
const s = require('./support.cjs');
const { assert } = s;

const PASSWORD = 'Member-2026!Demo';
/** 权限台账把令牌存在 sessionStorage 的这个键下。 */
const TOKEN_KEY = 'rbac-console.token';

/** 在独立浏览器里跑一段操作，结束时页面没有脚本错误。 */
async function inBrowser(run) {
  const browser = await s.launch();
  try {
    const opened = await s.open(browser);
    await run(opened);
    assert.deepEqual(opened.errors, []);
  } finally {
    await browser.close();
  }
}

/** 登录后先到工作台，再从工作台的链接进入个人中心。 */
async function toMine(page) {
  await page.locator('.topbar__crumb', { hasText: '工作台' }).waitFor();
  await page.getByRole('link', { name: '个人中心 →' }).click();
  await page.locator('.topbar__crumb', { hasText: '个人中心' }).waitFor();
}

/** 普通人员，不授任何角色。 */
function newMember(admin, code, tag) {
  return s.api(admin, '/api/users', 'POST', {
    username: `${code}-${tag}`, displayName: `人员${tag}`, password: PASSWORD, departmentId: null, personType: 'EMPLOYEE',
  });
}

/** 一个接入应用、其下一个菜单和一个接口。 */
async function appWithMenu(admin, code, name, tag) {
  const app = await s.api(admin, '/api/systems', 'POST', { code: `${code}-${tag}`, name: `${name}应用${tag}`, baseUrl: null });
  const menu = await s.api(admin, '/api/permissions', 'POST', {
    systemId: app.id, code: `${code}-menu-${tag}`, name: `${name}菜单${tag}`, type: 'MENU', menuPath: `/${code}`, parentId: null,
  });
  const resource = await s.api(admin, '/api/resources', 'POST', {
    systemId: app.id, name: `${name}接口${tag}`, method: 'GET', path: `/${code}/${tag}`, operationId: `${code}${tag}`, code: null,
  });
  return { app, menu, resource };
}

function storedToken(page) {
  return page.evaluate((key) => sessionStorage.getItem(key), TOKEN_KEY);
}

/** 个人中心“我的有效权限”里某项权限的条目。 */
function myPermission(page, name) {
  return page.locator('.origin', { hasText: name });
}

/** 在“用户”页按登录账号搜出人员并打开详细信息弹窗。 */
async function openPerson(page, username) {
  await page.getByPlaceholder('搜登录账号…').fill(username);
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await page.settle();
  await s.row(page, username).getByRole('button', { name: username, exact: true }).click();
  await page.settle();
  return page.getByRole('dialog');
}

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

// 测试类型：等价类
test('FR-22 退出登录清除本页令牌并回到登录页，后退或直接打开管理页都要求重新登录', { skip: s.skip }, async () => {
  await inBrowser(async ({ page }) => {
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '用户');
    assert.ok(await storedToken(page));

    await page.getByRole('button', { name: '退出登录', exact: true }).click();
    await page.waitForURL(/#\/login$/);
    assert.equal(await storedToken(page), null);

    await page.goBack();
    await page.waitForURL(/#\/login\?to=/);
    await page.evaluate(() => { window.location.hash = '#/users'; });
    await page.waitForURL(/#\/login\?to=.*users/);
    await page.locator('#username').waitFor();
    assert.equal(await page.locator('.rail').count(), 0);
  });
});

// 测试类型：边界值
test('FR-22 390 像素宽的窄屏：侧栏收成抽屉，打开导航进入用户页后抽屉收起，内容区没有横向溢出', { skip: s.skip }, async () => {
  await inBrowser(async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await s.login(page, s.admin.username, s.admin.password);
    const rail = await page.locator('.rail').boundingBox();
    assert.ok(rail.x + rail.width <= 0, '侧栏默认收在屏幕外');

    await page.getByRole('button', { name: '打开导航', exact: true }).click();
    await s.nav(page, '用户');
    await page.getByPlaceholder('搜登录账号…').waitFor();
    assert.equal(await page.locator('.rail--open').count(), 0, '选中菜单后抽屉收起');
    const overflow = await page.locator('.content').evaluate((el) => el.scrollWidth - el.clientWidth);
    assert.equal(overflow, 0, '内容区不横向滚动，宽表格在各自面板内滚动');
  });
});

// 测试类型：异常
test('FR-22 密码错误时登录页显示可读原因，不保存令牌、不进入系统', { skip: s.skip }, async () => {
  await inBrowser(async ({ page }) => {
    await page.goto(s.ui + '#/login');
    await page.locator('#username').fill(s.admin.username);
    await page.locator('#password').fill('Wrong-2026!Pass');
    await page.getByRole('button', { name: '登录系统' }).click();
    await page.locator('.notice--err', { hasText: '账号或密码错误' }).waitFor();
    assert.equal(await storedToken(page), null);
    assert.equal(await page.locator('.rail').count(), 0);
    assert.match(page.url(), /#\/login$/);
  });
});
