const { test } = require('node:test');
const s = require('./support.cjs');

// 测试类型：等价类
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

// 测试类型：边界值
test('FR-42 互斥规则可加第三个成员并填写最多同时持有，上限须小于成员数', { skip: s.skip }, async () => {
  const adminToken = await s.token();
  const tag = s.suffix();
  const roles = [];
  for (const i of [1, 2, 3]) roles.push(await s.api(adminToken, '/api/roles', 'POST', { code: `ssd-${tag}-${i}`, name: `互斥角色${i}-${tag}` }));
  const browser = await s.launch();
  let created;
  try {
    const { page, errors } = await s.open(browser);
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '职责约束');
    const click = name => page.getByRole('button', { name, exact: true }).click();
    await click('新建约束');
    await page.getByLabel('约束类型').selectOption('SSD');
    await click('添加成员');
    const members = ['第一个成员或先决项', '第二个成员或目标项', '第三个成员'];
    for (let i = 0; i < 3; i++) await page.getByLabel(members[i]).selectOption(String(roles[i].id));
    const threshold = page.getByLabel('最多同时持有');
    const submit = page.getByRole('button', { name: '创建并启用', exact: true });
    await threshold.fill('3');
    s.assert.ok(await submit.isDisabled(), '最多同时持有等于成员数时不能提交');
    await threshold.fill('2');
    await submit.click();
    await page.getByText('最多同时持有 2 项').waitFor();
    created = (await s.api(adminToken, '/api/constraints')).find(r => r.kind === 'SSD' && r.members.includes(roles[2].id));
    s.assert.equal(created.maximum, 2);
    s.assert.deepEqual([...created.members].sort((a, b) => a - b), roles.map(r => r.id).sort((a, b) => a - b));
    s.assert.deepEqual(errors, []);
  } finally {
    await browser.close();
    if (created) await s.api(adminToken, `/api/constraints/${created.id}`, 'DELETE');
  }
});

// 测试类型：异常
test('FR-40 创建约束时连点两次只提交一次，只建一条规则', { skip: s.skip }, async () => {
  const adminToken = await s.token();
  const tag = s.suffix();
  const roles = [];
  for (const i of [1, 2]) roles.push(await s.api(adminToken, '/api/roles', 'POST', { code: `twice-${tag}-${i}`, name: `连点角色${i}-${tag}` }));
  const browser = await s.launch();
  let rules = [];
  try {
    const { page, errors } = await s.open(browser);
    let posts = 0;
    // 创建请求晚 500 ms 再发往后端，第二次点击一定落在第一次请求返回之前
    await page.route('**/api/constraints', async route => {
      if (route.request().method() === 'POST') {
        posts++;
        await new Promise(resolve => setTimeout(resolve, 500));
      }
      await route.continue();
    });
    await s.login(page, s.admin.username, s.admin.password);
    await s.nav(page, '职责约束');
    await page.getByRole('button', { name: '新建约束', exact: true }).click();
    await page.getByLabel('约束类型').selectOption('SSD');
    await page.getByLabel('第一个成员或先决项').selectOption(String(roles[0].id));
    await page.getByLabel('第二个成员或目标项').selectOption(String(roles[1].id));
    await page.getByRole('button', { name: '创建并启用', exact: true }).dblclick();
    await page.getByText('约束已创建并启用').waitFor();
    rules = (await s.api(adminToken, '/api/constraints')).filter(r => r.members.includes(roles[0].id));
    s.assert.equal(posts, 1, '连点只提交一次');
    s.assert.equal(rules.length, 1);
    s.assert.deepEqual(errors, []);
  } finally {
    await browser.close();
    for (const rule of rules) await s.api(adminToken, `/api/constraints/${rule.id}`, 'DELETE');
  }
});
