/** FR-22 交互可用性：等价类、边界值与异常浏览器验收测试。 */
const { test } = require('node:test');
const {
  s, assert, PASSWORD, inBrowser, toMine, newMember, appWithMenu, storedToken, myPermission, openPerson,
} = require('./traceability-helpers.cjs');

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
