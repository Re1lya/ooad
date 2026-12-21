const { test } = require('node:test');
const s = require('./support.cjs');

// 测试类型：等价类
test('FR-12 FR-38 技术编码开关与权限接口绑定闭环', { skip: s.skip }, async () => {
  const tag = s.suffix();
  const administrator = await s.token();
  const app = await s.api(administrator, '/api/systems', 'POST', { code: 'mapping-' + tag, name: '映射测试 ' + tag });
  const permission = await s.api(administrator, '/api/permissions', 'POST', { systemId: app.id, code: 'menu-' + tag, name: '映射测试菜单', type: 'MENU' });
  const resource = await s.api(administrator, '/api/resources', 'POST', { systemId: app.id, name: '查看映射测试', method: 'GET', path: '/mapping', operationId: 'operation-' + tag, code: 'operation-' + tag });
  const browser = await s.launch();
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '前端权限');
    await page.getByRole('button', { name: app.name, exact: true }).click({ timeout: 2500 });
    await page.getByRole('button', { name: /映射测试菜单/ }).click();
    const mapping = page.getByRole('region', { name: 'API 权限映射' });
    await mapping.getByRole('searchbox', { name: '搜索同应用接口' }).fill('/mapping');
    await mapping.getByRole('button', { name: '绑定接口', exact: true }).click();
    await mapping.getByRole('button', { name: '解绑', exact: true }).waitFor();
    s.assert.equal(await mapping.getByText(resource.operationId, { exact: true }).count(), 0);
    await page.getByRole('switch', { name: '显示技术编码' }).click();
    await mapping.getByText(resource.operationId, { exact: true }).waitFor();
    s.assert.equal(await mapping.getByText(resource.operationId, { exact: true }).count(), 1);
    await mapping.getByRole('button', { name: '解绑', exact: true }).click();
    await mapping.getByRole('button', { name: '绑定接口', exact: true }).waitFor();
    s.assert.deepEqual(await s.api(administrator, `/api/permissions/${permission.id}/resources`), []);
    s.assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
