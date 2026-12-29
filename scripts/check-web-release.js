'use strict';
// 静态检查和发布共用。传入 push 前的提交时，额外检查本次网页变更是否有新说明。
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const path = require('node:path');
const root = path.join(__dirname, '..');
const historyPath = 'src/lib/web-releases.json';
const releases = require('../src/lib/web-releases.json');
const pkg = require('../package.json');
const lock = require('../package-lock.json');

function checkHistory(rows, version) {
  assert.equal(rows[0]?.version, version, '关于页首条须对应当前网页版本');
  const seen = new Set();
  for (const row of rows) {
    assert.ok(/^\d{4}-\d\d-\d\d$/.test(row.date) && new Date(row.date).toISOString().startsWith(row.date), '更新日期无效');
    assert.ok(Array.isArray(row.items) && row.items.length && row.items.every(i => typeof i === 'string' && i.trim()), '缺少变更说明');
    if (row.version) {
      assert.match(row.version, /^\d+\.\d+\.\d+$/);
      assert.ok(!seen.has(row.version), '版本重复 ' + row.version);
      seen.add(row.version);
    } else assert.ok(row.milestone?.trim(), '未发版的记录需要标题');
  }
}

function checkUpdate(paths, before, after) {
  for (const entry of before) {
    assert.ok(after.some(r => entry.version ? r.version === entry.version : r.milestone === entry.milestone && r.date === entry.date),
      '不能丢失已有更新记录 ' + (entry.version || entry.milestone));
  }
  if (!paths.some(p => /^(?:public\/|src\/|server\.js$|package(?:-lock)?\.json$)/.test(p) && p !== historyPath)) return;
  const current = after[0];
  const previous = before.find(r => r.version === current.version);
  assert.ok(!previous || current.items.some(item => !previous.items.includes(item)), '网页发生改动，请在关于页为本次更新新增说明');
  if (previous) {
    assert.ok(previous.items.every(item => current.items.includes(item)), '同一版本追加说明时请保留原记录');
    assert.ok(current.date >= previous.date, '更新日期不能早于上次发布');
  }
}

function main(base) {
  checkHistory(releases, pkg.version);
  assert.equal(lock.version, pkg.version);
  assert.equal(lock.packages[''].version, pkg.version);
  const git = (...args) => execFileSync('git', args, { cwd: root, encoding: 'utf8' });
  if (base !== undefined) {
    const versions = new Set(releases.map(r => 'v' + r.version));
    for (const tag of git('tag', '--merged', 'HEAD', '--list', 'v*').split(/\r?\n/)) {
      if (/^v\d+\.\d+\.\d+$/.test(tag)) assert.ok(versions.has(tag), '关于页缺少历史标签 ' + tag);
    }
  }
  if (base && !/^0+$/.test(base)) {
    assert.match(base, /^[0-9a-f]{7,64}$/i);
    const files = git('diff', '--name-only', '--no-renames', base, '--', 'public', 'src', 'server.js', 'package.json', 'package-lock.json').trim().split('\n');
    const existed = git('ls-tree', '--name-only', base, '--', historyPath).trim();
    const previous = existed ? JSON.parse(git('show', base + ':' + historyPath)) : [];
    checkUpdate(files, previous, releases);
  }
  console.log('网页更新记录通过校验 v' + pkg.version + ' · ' + releases.length + ' 条');
}
if (require.main === module) main(process.argv[2]);
module.exports = { checkHistory, checkUpdate };
