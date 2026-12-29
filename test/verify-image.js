'use strict';
// 在临时 Compose 项目中验证登录、更新记录和重建后的持久化。
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { randomBytes } = require('node:crypto');
const { setTimeout: wait } = require('node:timers/promises');
const { version } = require('../package.json');

async function check(user, password) {
  const url = 'http://127.0.0.1:5111';
  const request = (route, opts = {}) => fetch(url + route, { redirect: 'manual', signal: AbortSignal.timeout(4000), ...opts });
  for (let i = 0; i < 60; i++) {
    if (await request('/healthz').then(r => r.ok).catch(() => false)) break;
    await wait(500);
  }
  assert.equal((await (await request('/healthz')).json()).ok, true);
  assert.equal((await request('/about')).status, 302);
  const login = await request('/login');
  const csrf = /name="_csrf"\s+value="([^"]+)"/.exec(await login.text())[1];
  const cookie = res => res.headers.getSetCookie().map(c => c.split(';')[0]).join('; ');
  const session = await request('/login', {
    method: 'POST', headers: { cookie: cookie(login) },
    body: new URLSearchParams({ _csrf: csrf, username: user, password })
  });
  assert.equal(session.status, 302);
  const about = await request('/about', { headers: { cookie: cookie(session) } });
  assert.equal(about.status, 200);
  assert.ok((await about.text()).includes('v' + version));
  assert.equal((await request('/static/js/workspace.js')).status, 200);
}

async function main() {
  if (process.env.GITHUB_ACTIONS !== 'true') throw Error('Only run on a clean GitHub Actions runner.');
  const random = () => randomBytes(24).toString('hex');
  const env = { ...process.env, SESSION_SECRET: random(), ADMIN_USER: 'smoke', ADMIN_PASSWORD: random() };
  const compose = (...args) => execFileSync('docker', ['compose', '--project-name', 'xiaoju-smoke', ...args], { env, stdio: 'inherit' });
  try {
    compose('up', '-d', '--pull', 'never');
    await check(env.ADMIN_USER, env.ADMIN_PASSWORD);
    const original = env.ADMIN_PASSWORD;
    env.ADMIN_PASSWORD = random();
    compose('up', '-d', '--force-recreate', '--pull', 'never');
    await check(env.ADMIN_USER, original);
    console.log('Image OK: health, login, About, assets and persistent database.');
  } finally {
    compose('down');
  }
}
main().catch(err => { console.error(err); process.exitCode = 1; });
