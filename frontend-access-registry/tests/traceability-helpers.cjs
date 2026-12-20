/**
 * FR-16 演示页面、FR-21 前端任务闭环、FR-22 交互可用性：每条需求各有等价类、边界值、异常三个独立用例。
 * 每个用例独立登录，用带随机后缀的合成数据，读写都经真实后端接口。
 */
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


module.exports = { s, assert, PASSWORD, TOKEN_KEY, inBrowser, toMine, newMember, appWithMenu, storedToken, myPermission, openPerson };
