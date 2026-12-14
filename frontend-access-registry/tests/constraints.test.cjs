const { test } = require('node:test');
const s = require('./support.cjs');

test('FR-40 职责约束的创建、停用、启用与删除', { skip: s.skip }, async () => {
  const browser = await s.launch();
  try {
    const { page, traffic, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '职责约束');
    const click = name => page.getByRole('button', { name, exact: true }).click();
    await click('新建约束');
    await page.getByLabel('直接授权上限').fill('100');
    await click('创建并启用');
    await click('停用');
    await click('启用');
    await click('删除');
    await s.answer(page, true, '确认删除');
    await page.getByText('暂无职责约束').waitFor();
    s.assert.ok(traffic.requests.some(r => r.menu === 'constraints' && r.method === 'POST' && r.url.endsWith('/api/constraints')));
    s.assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
