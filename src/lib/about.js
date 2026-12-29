'use strict';
/** 反馈地址可以通过 HOMELEDGER_GITHUB_REPO 覆盖。 */
const GITHUB_REPO = 'https://github.com/Panda-995/xiaoju-ledger';
const UPSTREAM = {
  name: '家账簿 HomeLedger（原版）',
  url: 'https://github.com/sucraft-hub/homeledger',
  author: '蘇先生',
};

const APP = {
  name: '小橘记账',
  slogan: '自己记，和家人一起管。',
  description: '小橘记账是为个人和家庭重构的自托管记账应用。随手记一笔、拍照录入账单，按月查看开销、预算和订阅。账本和附件保存在自己的服务器上。',
  author: 'Panda-995',
  maintainerNote: '由 Panda-995 重构与维护',
  aiNote: '本项目的部分代码与文档由 AI 辅助生成。',
};

/** 功能亮点（关于页卡片） */
const FEATURES = [
  { ico: '🤖', title: 'AI 智能记账', desc: '发一句「午饭 35 元」或一张账单截图，自动识别并入库' },
  { ico: '🧾', title: '订阅扣费', desc: '管理软件/网站的每月自动扣费，月均与年化成本一目了然' },
  { ico: '🎯', title: '预算与目标', desc: '分类预算超支预警，储蓄目标进度可视' },
  { ico: '🤝', title: '借贷台账', desc: '人情往来、借入借出，到期自动提醒' },
  { ico: '📥', title: '账单导入', desc: '支持微信 Excel 账单和微信、支付宝 CSV 预览与归类' },
  { ico: '🔌', title: '开放 API', desc: '通过令牌接入移动客户端、脚本和自动化工具' },
];

/** 关于页及发布检查共用同一份记录。 */
const CHANGELOG = require('./web-releases.json');

/** 技术栈（关于页展示） */
const TECH = [
  { name: 'Node.js ≥ 22', desc: '零原生依赖，纯 JS 单进程' },
  { name: 'SQLite', desc: 'node:sqlite 内置驱动，数据自持' },
  { name: 'EJS SSR', desc: '服务端渲染，低带宽也流畅' },
  { name: '飞牛 fnOS', desc: 'fpk 应用包，桌面内嵌运行' },
];

/**
 * 仓库地址：环境变量 HOMELEDGER_GITHUB_REPO 优先，其次下方 GITHUB_REPO。
 * 运行时读取，便于测试与不同环境覆盖。
 */
function repoUrl() {
  const repo = String(process.env.HOMELEDGER_GITHUB_REPO || GITHUB_REPO || '').trim();
  return repo.replace(/\/+$/, '');
}

/** GitHub Issues 入口（未配置仓库时返回 null，由页面降级展示） */
function issuesUrl() {
  const repo = repoUrl();
  if (!repo || !/^https:\/\/github\.com\/[\w.-]+\/[\w.-]+$/.test(repo)) return null;
  return repo + '/issues';
}

module.exports = { APP, FEATURES, CHANGELOG, TECH, GITHUB_REPO, UPSTREAM, repoUrl, issuesUrl };
