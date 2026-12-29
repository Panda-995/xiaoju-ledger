'use strict';
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const root = path.join(__dirname, '..');
const web = require('../src/lib/web-releases.json');
const android = require('../android/app/src/main/assets/releases.json');
const manifest = fs.readFileSync(path.join(root, 'android/app/src/main/AndroidManifest.xml'), 'utf8');
const readme = path.join(root, 'README.md');
const start = '<!-- releases:start -->';
const end = '<!-- releases:end -->';

function section(name, rows) {
  function record(row, level) {
    const label = row.version ? 'v' + row.version : row.milestone + '（补记）';
    return level + ' ' + label + ' · ' + row.date + '\n\n' + row.items.map(s => '- ' + s).join('\n');
  }
  return [
    '### ' + name + ' ' + record(rows[0], '').trimStart(),
    '<details>\n<summary>展开' + name + '历史更新（' + (rows.length - 1) + ' 条）</summary>',
    ...rows.slice(1).map(r => record(r, '####')),
    '</details>'
  ].join('\n\n');
}

function sync(checkOnly) {
  assert.equal(android[0].version, /android:versionName="([^"]+)"/.exec(manifest)[1], '请同步安卓版本与更新记录');
  assert.equal(new Set(android.map(row => row.version)).size, android.length, '安卓版本重复');
  assert.ok(android.every(row => row.version && row.date && row.items?.length), '安卓更新说明不完整');
  const raw = fs.readFileSync(readme, 'utf8');
  const source = raw.replace(/\r\n/g, '\n');
  const from = source.indexOf(start);
  const to = source.indexOf(end);
  assert.ok(from >= 0 && to > from, 'README 缺少更新记录标记');
  const next = [source.slice(0, from + start.length), section('网页端', web), section('Android', android), source.slice(to)].join('\n\n');
  if (next !== source) {
    if (checkOnly) throw Error('README 更新记录不同步，请执行 node scripts/update-readme.js');
    fs.writeFileSync(readme, raw.includes('\r\n') ? next.replace(/\n/g, '\r\n') : next);
  }
  console.log('README 已同步网页端 ' + web.length + ' 条、安卓端 ' + android.length + ' 条版本记录');
}

if (require.main === module) sync(process.argv.includes('--check'));
module.exports = sync;
