'use strict';
/**
 * 可选的浏览器回归，需 Playwright 和 Chromium，不修改项目依赖或用户账本。
 * node test/verify-web-ui.js
 * 可选环境变量 HL_PLAYWRIGHT 指向 playwright-core，HL_CHROME 指向 Chrome 可执行文件。
 */
const assert = require('node:assert/strict');
const { once } = require('node:events');
const { mkdtempSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { randomUUID } = require('node:crypto');
const { setTimeout: wait } = require('node:timers/promises');
const { chromium } = require(process.env.HL_PLAYWRIGHT || 'playwright');

async function test(browser, url, db) {
  const errors = [];
  const ctx = await browser.newContext({ baseURL: url, viewport: { width: 360, height: 600 }, hasTouch: true });
  const page = await ctx.newPage();
  page.setDefaultTimeout(5000);
  page.on('pageerror', e => errors.push(e.message));
  const goto = async route => assert.equal((await page.goto(route)).status(), 200, route);
  const shown = selector => page.locator(selector).first().waitFor({ state: 'visible' });
  const inside = async selector => {
    await shown(selector);
    const box = await page.locator(selector).first().boundingBox();
    const { width, height } = page.viewportSize();
    assert.ok(box.x >= -1 && box.y >= -1 && box.x + box.width <= width + 1 && box.y + box.height <= height + 1,
      selector + ' ' + JSON.stringify(box));
  };
  const esc = () => page.keyboard.press('Escape');
  await goto('/login');
  await page.fill('[name=username]', 'admin');
  await page.fill('[name=password]', 'admin123456');
  await page.click('button[type=submit]');
  await shown('.topbar');

  let filePrompts = 0;
  page.on('filechooser', () => filePrompts++);
  await page.tap('#userMenuBtn .avatar');
  await shown('#userMenuDrop');
  assert.equal(filePrompts, 0);
  await esc();
  assert.equal(await page.getAttribute('#userMenuBtn', 'aria-expanded'), 'false');
  await page.click('#navBurger');
  await shown('#sidebarNav[open]');
  await esc();
  await page.waitForSelector('#sidebarNav', { state: 'hidden' });
  await page.click('.balances');
  const [list, next] = await Promise.all(['.balance-list', '.home-ledger'].map(s => page.locator(s).boundingBox()));
  assert.ok(list.y + list.height <= next.y);
  await goto('/transactions/new');
  await page.click('.hl-date-trigger');
  await wait(250);
  await inside('.hl-date-menu');
  await page.click('[data-goyears]');
  await shown('[data-year]');
  await esc();
  assert.equal(await page.getAttribute('.hl-date-trigger', 'aria-expanded'), 'false');
  const select = '.entry-main .hl-select-trigger:not(:disabled)';
  await page.click(select);
  await page.click('h1');
  await page.click(select);
  await wait(180);
  await inside('.hl-select.open .hl-select-menu');
  await esc();
  await page.fill('#f-amount', '38.70');
  for (const type of ['income', 'transfer', 'expense']) await page.click('[data-type="' + type + '"]');
  await page.click('.cat-section:not(.hidden) .cat-item:visible');
  await page.fill('#catSearch', '不存在的分类');
  await shown('#catEmpty');
  await page.press('#catSearch', 'Escape');
  assert.equal(await page.inputValue('#catSearch'), '');
  await page.fill('#catSearch', '午餐');
  await page.press('#catSearch', 'Enter');
  assert.match(await page.innerText('#cat-hint'), /午餐/);
  assert.equal(await page.inputValue('#catSearch'), '');
  await page.fill('#catSearch', '交通');
  await page.click('[data-type=income]');
  assert.equal(await page.inputValue('#catSearch'), '');
  await page.click('[data-type=expense]');
  assert.match(await page.innerText('#cat-hint'), /午餐/);
  await page.fill('[name=merchant]', '网页测试商家');
  await page.fill('[name=note]', '草稿保留测试');
  for (let i = 0; i < 3; i++) await page.click('.theme-link');
  await page.waitForFunction(() => document.documentElement.dataset.theme === 'dark');
  assert.equal(await page.inputValue('#f-amount'), '38.70');
  assert.equal(await page.inputValue('[name=note]'), '草稿保留测试');
  await page.click('#aiTopBtn');
  await wait(260);
  await inside('#aiText');
  await page.locator('#aiText').pressSequentially('35');
  await page.dispatchEvent('#aiText', 'keydown', { key: 'Enter', isComposing: true });
  assert.equal(await page.inputValue('#aiText'), '35');
  await esc();
  await page.click('#submit-btn');
  await page.waitForURL(u => u.pathname !== '/transactions/new');
  await goto('/transactions?q=' + encodeURIComponent('网页测试商家'));
  assert.equal(await page.getAttribute('html', 'data-theme'), 'dark');
  assert.equal(await page.locator('.txn').count(), 1);
  await page.check('.bulk-item');
  await page.click('#bulk-toggle');
  await wait(210);
  await inside('#bulk-bar button[value=reimburse]');
  await page.click('#bulk-tools .hl-select-trigger');
  await esc();
  assert.ok(await page.locator('#bulk-tools').isVisible());
  await page.fill('#bulk-tools [name=tag]', '测试标签');
  await page.keyboard.press('Enter');
  assert.match(await page.innerText('.modal-body'), /加标签/);
  await esc();
  await page.waitForSelector('.modal-mask', { state: 'detached' });
  await page.click('#bulk-cancel');
  assert.equal(await page.locator('.bulk-item:checked').count(), 0);
  await page.setViewportSize({ width: 320, height: 345 });
  await page.locator('.txn').first().press('Enter');
  await wait(280);
  await inside('.txn-detail [data-act=del]');
  await page.click('[data-act=del]');
  await shown('.modal.danger');
  await esc();
  await shown('.txn-detail');
  await page.click('[data-act=del]');
  await page.click('[data-act=ok]');
  await page.waitForSelector('.txn', { state: 'detached' });
  assert.equal(await page.locator('.txn').count(), 0);
  console.log('PASS 触屏菜单、弹层与账单新增/删除');

  await page.setViewportSize({ width: 1280, height: 800 });
  await goto('/reports');
  await page.click('[aria-controls=byDay]');
  await page.click('[aria-controls=byCategory]');
  await page.click('[aria-controls=byAsset]');
  await shown('#byAsset');
  assert.equal(new URL(page.url()).hash, '#byAsset');
  const duration = () => page.locator('.view-tabs').evaluate(el =>
    parseFloat(getComputedStyle(el, '::before').transitionDuration));
  assert.ok(await duration() > .1);
  await page.emulateMedia({ reducedMotion: 'reduce' });
  assert.ok(await duration() < .001);
  await goto('/?month=2001-02');
  assert.equal(await page.locator('#recentPanel .txn').count(), 0);
  await goto('/calendar?month=2001-02');
  assert.match(await page.getAttribute('#selectedDay a', 'href'), /2001-02-01/);
  await goto('/');
  await page.click('.balances');
  await inside('.balance-list');
  const balances = await page.locator('.balance-list').boundingBox();
  const chart = await page.locator('.home-ledger').boundingBox();
  assert.ok(balances.y + balances.height <= chart.y);
  await page.click('.theme-link');
  await page.waitForFunction(() => document.documentElement.dataset.theme === 'light');
  console.log('PASS 报表切换、减少动效、跨月日期与桌面布局');

  await page.click('#railToggle');
  assert.equal(await page.getAttribute('#railToggle', 'aria-expanded'), 'false');
  await page.keyboard.press('Control+k');
  await page.fill('#jumpText', '预算');
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  await page.waitForURL('**/budgets');
  assert.equal(await page.getAttribute('#railToggle', 'aria-expanded'), 'false');
  await page.click('#railToggle');
  await page.click('.quick-find');
  await page.fill('#jumpText', '公司食堂');
  await page.keyboard.press('Enter');
  await shown('.bill-search input');
  assert.equal(await page.inputValue('.bill-search input'), '公司食堂');
  await page.keyboard.press('Control+k');
  await page.fill('#jumpText', '更新');
  await esc();
  await page.waitForSelector('#sidebarNav', { state: 'hidden' });
  await page.keyboard.press('Control+k');
  await page.fill('#jumpText', '更新');
  await page.keyboard.press('Enter');
  await page.waitForURL('**/about');
  await goto('/settings');
  await page.click('.tabs a[href="#env"]');
  await page.click('.tabs a[href="/about#updates"]');
  await page.waitForURL('**/about#updates');
  await inside('#releaseFilter');
  await page.fill('#releaseFilter', 'v1.2.1');
  assert.equal(await page.locator('.release-log details:visible[open]').count(), 1);
  await page.fill('#releaseFilter', '没有这个版本');
  await shown('#releaseEmpty');
  await page.fill('#releaseFilter', '');
  assert.equal(await page.locator('.release-log details:visible[open]').count(), 1);
  console.log('PASS 侧栏记忆、快捷键、功能与商家搜索、版本筛选');

  await goto('/transactions?kind=expense');
  const ids = await page.locator('.txn').evaluateAll(rows => rows.slice(0, 2).map(row => row.dataset.txnId));
  await page.locator('.txn-title').first().click();
  await shown('.txn-detail [data-act=edit]');
  const editId = () => page.getAttribute('.txn-detail [data-act=edit]', 'href');
  assert.equal(await editId(), '/transactions/' + ids[0] + '/edit');
  assert.ok(await page.isDisabled('.txn-detail [data-act=prev]'));
  await page.click('.txn-detail [data-act=next]');
  await shown('.txn-detail [data-act=edit][href="/transactions/' + ids[1] + '/edit"]');
  await page.keyboard.press('ArrowLeft');
  await shown('.txn-detail [data-act=edit][href="/transactions/' + ids[0] + '/edit"]');
  await esc();
  await page.waitForSelector('.txn-detail', { state: 'detached' });
  assert.equal(page.url(), url + '/transactions?kind=expense');
  console.log('PASS 连续查账、详情编辑目标及返回筛选位置');

  await goto('/');
  await page.focus('.day-bars a:first-child');
  await page.keyboard.press('ArrowRight');
  assert.match(await page.innerText('.pulse-label'), /^2 日/);
  await page.keyboard.press('Enter');
  await shown('#selectedDay');
  assert.match(new URL(page.url()).searchParams.get('date'), /-02$/);
  await page.setViewportSize({ width: 360, height: 680 });
  await goto('/');
  const bars = page.locator('.day-bars');
  await bars.scrollIntoViewIfNeeded();
  const bounds = await bars.boundingBox();
  const touch = await ctx.newCDPSession(page);
  for (const [type, fraction] of [['touchStart', .1], ['touchMove', .35], ['touchMove', .75], ['touchEnd', 0]]) {
    await wait(65);
    await touch.send('Input.dispatchTouchEvent', {
      type, touchPoints: fraction ? [{ x: bounds.x + bounds.width * fraction, y: bounds.y + 18 }] : []
    });
  }
  await touch.detach();
  await wait(420); // 留出触屏惯性手势结束的时间，再点击目标。
  await inside('.pulse-detail');
  const picked = await page.getAttribute('.day-bars a.reading', 'href');
  assert.equal(await page.getAttribute('.pulse-detail', 'href'), url + picked);
  await page.tap('.pulse-detail');
  await shown('#selectedDay');
  assert.equal(page.url(), url + picked);
  console.log('PASS 支出柱图方向键选日和手机横滑进入当天明细');

  // 长金额、长账户名和同日 100 笔以上。改动只在本次测试的临时 SQLite 库中。
  db.run("UPDATE accounts SET name=?", '测试账户'.repeat(20));
  db.run("UPDATE transactions SET amount_cents=123456789012, amount_base_cents=123456789012, txn_date=? WHERE id=1", db.todayStr());
  db.recalcBalances(1);
  const before = db.get("SELECT COUNT(*) AS count FROM transactions WHERE txn_date=? AND deleted_at IS NULL", db.todayStr());
  db.tx(() => {
    for (let i = 0; i < 105; i++) {
      db.run("INSERT INTO transactions (ledger_id, user_id, type, amount_cents, amount_base_cents, txn_date, created_at, updated_at) VALUES (1,1,'expense',100,100,?,?,?)",
        db.todayStr(), db.nowStr(), db.nowStr());
    }
  });
  await goto('/');
  assert.ok((await page.innerText('.today-strip')).includes((Number(before.count) + 105) + ' 笔'));
  await goto('/calendar');
  await shown('#selectedDay a[href*="from="]');
  for (const width of [320, 900]) {
    await page.setViewportSize({ width, height: 740 });
    for (const route of ['/', '/calendar', '/reports', '/transactions', '/accounts']) {
      await goto(route);
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), width + ' ' + route);
    }
  }
  console.log('PASS 同日超过 100 笔、长名称和大额账单');

  db.run("UPDATE ledger_members SET role='viewer'");
  await goto('/transactions');
  assert.equal(await page.locator('.bulk-item,.txn-act,.entry-action,.mobile-nav .fab').count(), 0);
  await page.click('.txn-title');
  await shown('.txn-detail .txn-detail-amt');
  await page.click('.txn-detail [data-act=next]');
  await page.waitForFunction(() => document.querySelector('.detail-pos').textContent.startsWith('2 /'));
  assert.equal(await page.locator('.txn-detail [data-act=del], .txn-detail [data-act=edit]').count(), 0);
  assert.deepEqual(errors, []);
  console.log('PASS 只读账本');
}

async function main() {
  const root = path.join(__dirname, '..');
  const dir = mkdtempSync(path.join(tmpdir(), 'homeledger-ui-'));
  process.env.DATA_DIR = dir;
  process.env.SESSION_SECRET = randomUUID();
  const db = require('../src/db');
  const port = 18000 + Math.floor(Math.random() * 10000);
  const url = 'http://127.0.0.1:' + port;
  let server, browser;
  try {
    db.init();
    assert.equal(db.getSetting('site.name'), '小橘记账');
    for (const name of ['家账簿', '小林的账本']) {
      db.run("DELETE FROM settings WHERE key='migration.xiaojuName'");
      db.setSetting('site.name', name);
      db.reopenDatabase();
      assert.equal(db.getSetting('site.name'), name === '家账簿' ? '小橘记账' : name);
    }
    db.setSetting('site.name', '家账簿');
    db.reopenDatabase();
    assert.equal(db.getSetting('site.name'), '家账簿');
    db.setSetting('site.name', '小橘记账');
    console.log('PASS 默认站点名迁移与自定义名称保留');
    require('../scripts/seed-demo');
    server = spawn(process.execPath, ['server.js'], {
      cwd: root, env: { ...process.env, PORT: String(port), HOST: '127.0.0.1', NODE_ENV: 'test' },
      stdio: ['ignore', 'ignore', 'inherit']
    });
    for (let i = 0; i < 50; i++) {
      await wait(120);
      if (server.exitCode !== null || i === 49) throw Error('无法启动测试服务');
      if (await fetch(url + '/healthz').then(r => r.ok).catch(() => false)) break;
    }
    browser = await chromium.launch({ executablePath: process.env.HL_CHROME });
    await test(browser, url, db);
  } finally {
    await browser?.close();
    if (server && server.exitCode === null) {
      const done = once(server, 'exit');
      server.kill();
      await done;
    }
    db.db.close();
    rmSync(dir, { recursive: true, force: true, maxRetries: 3 });
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
