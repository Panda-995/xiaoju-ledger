/* ============================================================
   小橘记账 — 前端增强脚本
   仅做「渐进增强」：页面在无 JS 时依然完整可用
   ============================================================ */
(function () {
  'use strict';

  const $ = (s, r) => (r || document).querySelector(s);
  const $$ = (s, r) => Array.prototype.slice.call((r || document).querySelectorAll(s));
  const csrf = (document.querySelector('meta[name="csrf"]') || {}).content || '';
  const money = (cents) => '¥' + (Math.abs(Number(cents) || 0) / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  /* ------------------------------ Toast ------------------------------ */
  function toast(message, type) {
    let box = $('#toast-box');
    if (!box) {
      box = document.createElement('div');
      box.id = 'toast-box';
      box.style.cssText = 'position:fixed;left:50%;top:18px;transform:translateX(-50%);z-index:200;display:flex;flex-direction:column;gap:8px;pointer-events:none';
      box.setAttribute('role', 'status');
      document.body.appendChild(box);
    }
    const host = $$('dialog[open]').pop() || document.body;
    if (box.parentNode !== host) host.appendChild(box);
    const el = document.createElement('div');
    el.className = 'flash ' + (type || 'info');
    el.style.cssText = 'box-shadow:var(--shadow);margin:0;min-width:220px;max-width:90vw';
    el.innerHTML = '<span>' + esc(message) + '</span>';
    box.appendChild(el);
    setTimeout(() => { el.style.transition = 'opacity .3s'; el.style.opacity = '0'; setTimeout(() => el.remove(), 320); }, 3200);
  }
  window.hlToast = toast;

  /* ---------------------------- 图片读取 ---------------------------- */
  function fileToDataUrl(file) {
    return new Promise((resolve, reject) => {
      const fr = new FileReader();
      fr.onload = () => resolve(fr.result);
      fr.onerror = () => reject(new Error('读取文件失败'));
      fr.readAsDataURL(file);
    });
  }

  /* ------------------------ 自定义下拉框（全端统一） ------------------------ */
  /* 原生 select 保留在 DOM（隐藏）负责取值与提交；触发态由 .hl-select 渲染。
     桌面与触屏统一使用自定义样式（交互一致）；加 data-native 可强制跳过增强。 */

  // 日期与下拉共用一个活动面板。DOM 隐藏、焦点与展开状态始终一起更新。
  let picker = null;
  function closePicker(restoreFocus = false) {
    if (!picker) return;
    const { wrap, menu, btn } = picker;
    picker = null;
    if (menu.hidePopover && menu.isConnected) menu.hidePopover();
    wrap.classList.remove('open');
    btn.setAttribute('aria-expanded', 'false');
    if (restoreFocus) btn.focus({ preventScroll: true });
  }

  function placePicker() {
    if (!picker) return;
    const { wrap, menu } = picker;
    const rect = wrap.getBoundingClientRect();
    const viewport = window.visualViewport;
    const top = viewport?.offsetTop || 0;
    const bottom = top + (viewport?.height || window.innerHeight);
    const left = viewport?.offsetLeft || 0;
    const width = viewport?.width || document.documentElement.clientWidth;
    const upper = Math.max(top, $('.topbar')?.getBoundingClientRect().bottom || 0) + 6;
    let lower = bottom - 8;
    for (const el of $$('.mobile-nav, .entry-save, #bulk-bar')) {
      if (el.offsetHeight && !el.contains(wrap)) lower = Math.min(lower, el.getBoundingClientRect().top - 6);
    }
    if (!rect.width || rect.bottom < top || rect.top > bottom) return closePicker();
    // 空间不够时允许覆盖触发器，优先完整显示日历和底部操作。
    const minY = lower - upper < 170 ? top + 6 : upper;
    const maxY = lower - upper < 170 ? bottom - 6 : lower;
    const w = Math.min(width - 16, menu.classList.contains('hl-date-menu') ? 282 : Math.max(rect.width, 230));
    menu.style.width = w + 'px';
    menu.style.maxHeight = Math.min(menu.classList.contains('hl-date-menu') ? 420 : 302, maxY - minY) + 'px';
    const h = menu.offsetHeight;
    const above = maxY - rect.bottom < h + 6 && rect.top - minY > maxY - rect.bottom;
    const x = Math.max(left + 8, Math.min(rect.left, left + width - w - 8));
    const y = Math.max(minY, Math.min(above ? rect.top - h - 6 : rect.bottom + 6, maxY - h));
    menu.style.left = (menu.showPopover ? x : x - rect.left) + 'px';
    menu.style.top = (menu.showPopover ? y : y - rect.top) + 'px';
  }

  function openPicker(wrap, menu, btn) {
    closePicker();
    picker = { wrap, menu, btn };
    btn.setAttribute('aria-expanded', 'true');
    wrap.classList.add('open');
    if (menu.showPopover) {
      menu.popover = 'manual';
      menu.showPopover();
    }
    placePicker();
  }

  function dismissOutside(e) {
    if (picker && !picker.wrap.contains(e.target)) closePicker();
  }
  document.addEventListener('click', dismissOutside, true);
  document.addEventListener('focusin', dismissOutside);
  document.addEventListener('keydown', e => {
    if (picker && e.key === 'Escape') { e.preventDefault(); closePicker(true); }
  });
  let pendingPlace = false;
  function schedulePlace() {
    if (!picker || pendingPlace) return;
    pendingPlace = true;
    requestAnimationFrame(() => { pendingPlace = false; placePicker(); });
  }
  window.addEventListener('resize', schedulePlace);
  window.addEventListener('scroll', schedulePlace, { passive: true });
  window.visualViewport?.addEventListener('resize', schedulePlace);
  window.visualViewport?.addEventListener('scroll', schedulePlace);

  function optionLabel(opt) {
    return (opt ? opt.textContent : '').replace(/\s+/g, ' ').trim();
  }

  function enhanceSelect(sel) {
    if (sel.dataset.hlEnhanced || sel.multiple || sel.closest('.hl-select')) return;
    sel.dataset.hlEnhanced = '1';
    const wrap = document.createElement('span');
    wrap.className = 'hl-select';
    sel.parentNode.insertBefore(wrap, sel);
    wrap.appendChild(sel);
    sel.classList.add('hidden');

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'hl-select-trigger';
    if (sel.hasAttribute('aria-label')) btn.setAttribute('aria-label', sel.getAttribute('aria-label'));
    btn.setAttribute('aria-haspopup', 'listbox');
    btn.setAttribute('aria-expanded', 'false');
    btn.innerHTML =
      '<span class="hl-select-label"></span>' +
      '<span class="hl-select-caret"><svg class="icon sm"><use href="#i-chevron-down"></use></svg></span>';
    // 禁用下拉（如「成员」占位）保留可见但不可展开，避免留下空白缺口
    if (sel.disabled) { btn.disabled = true; wrap.classList.add('hl-disabled'); }
    wrap.appendChild(btn);
    const labelEl = $('.hl-select-label', btn);

    // 菜单容器懒创建：未展开时不渲染空壳；关闭后由 CSS（.hl-select-menu 默认 display:none）隐藏
    let menu = null;
    function ensureMenu() {
      if (menu) return menu;
      menu = document.createElement('div');
      menu.className = 'hl-select-menu';
      menu.setAttribute('role', 'listbox');
      menu.addEventListener('keydown', onMenuKey);
      wrap.appendChild(menu);
      return menu;
    }

    function renderLabel() {
      const opt = sel.options[sel.selectedIndex];
      labelEl.innerHTML = optionInner(opt);
      labelEl.classList.toggle('ph', !sel.value);
    }

    /** 选项内容：首个 emoji/图形符号作图标列；尾部「（说明）」拆成右侧副文本 */
    function optionInner(opt) {
      const label = optionLabel(opt);
      if (!label) return '<span class="ph">请选择…</span>';
      const m = /^((?:\uD83C[\uDF00-\uDFFF]|\uD83D[\uDC00-\uDE4F\uDE80-\uDEFF]|[\u2600-\u27BF]|\uFE0F|\u200D|[\u{1F000}-\u{1FAFF}]|[\u2190-\u21FF])+)\s*(.*)$/u.exec(label);
      let ico = '';
      let rest = label;
      if (m && m[1]) { ico = '<span class="opt-ico">' + esc(m[1]) + '</span>'; rest = m[2]; }
      const sub = /^(.*?)\s*（([^）]*)）\s*$/.exec(rest);
      const main = sub ? sub[1] : rest;
      const subHtml = sub ? '<span class="opt-sub">' + esc(sub[2]) + '</span>' : '';
      return ico + '<span class="opt-label">' + esc(main) + '</span>' + subHtml;
    }

    function buildMenu() {
      menu.innerHTML = '';
      let empty = true;
      const addOpt = (opt) => {
        if (!opt) return;
        empty = false;
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'hl-select-opt' + (opt.selected ? ' selected' : '');
        b.setAttribute('role', 'option');
        b.setAttribute('aria-selected', opt.selected ? 'true' : 'false');
        if (opt.disabled) b.disabled = true;
        b.innerHTML = optionInner(opt) +
          '<svg class="icon sm checkmark"><use href="#i-check"></use></svg>';
        b.title = optionLabel(opt);
        b.addEventListener('click', () => {
          if (sel.value !== opt.value) {
            sel.value = opt.value;
            sel.dispatchEvent(new Event('change', { bubbles: true }));
          }
          toggle(false);
          btn.focus();
        });
        menu.appendChild(b);
      };
      Array.prototype.forEach.call(sel.children, (child) => {
        if (child.tagName === 'OPTGROUP') {
          const g = document.createElement('div');
          g.className = 'hl-select-group';
          g.textContent = child.label;
          menu.appendChild(g);
          Array.prototype.forEach.call(child.children, addOpt);
        } else if (child.tagName === 'OPTION') {
          addOpt(child);
        }
      });
      if (empty) menu.innerHTML = '<div class="hl-select-empty">暂无可选项</div>';
    }

    function toggle(force) {
      if (btn.disabled) return;
      const wantOpen = force ?? (picker?.wrap !== wrap);
      if (!wantOpen) return closePicker();
      ensureMenu();
      buildMenu();
      openPicker(wrap, menu, btn);
      const cur = $('.hl-select-opt.selected:enabled', menu) || $('.hl-select-opt:enabled', menu);
      if (cur) {
        cur.focus({ preventScroll: true });
        menu.scrollTop = Math.max(0, cur.offsetTop - menu.clientHeight / 2);
      }
    }

    function onMenuKey(e) {
      const opts = $$('.hl-select-opt', menu);
      const idx = opts.indexOf(document.activeElement);
      const step = (from, dir) => {
        let i = from;
        do { i += dir; } while (i >= 0 && i < opts.length && opts[i].disabled); // 跳过 disabled 项
        return i >= 0 && i < opts.length ? opts[i] : null;
      };
      if (e.key === 'Escape') { e.preventDefault(); toggle(false); btn.focus(); }
      else if (e.key === 'ArrowDown') { e.preventDefault(); const n = step(idx, 1) || step(-1, 1); if (n) n.focus(); }
      else if (e.key === 'ArrowUp') { e.preventDefault(); const n = step(idx, -1) || step(-1, -1); if (n) n.focus(); }
      else if (e.key === 'Tab') { toggle(false); }
    }

    btn.addEventListener('keydown', (e) => {
      if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(e.key)) { e.preventDefault(); toggle(true); }
    });
    btn.addEventListener('click', () => toggle());
    sel.addEventListener('change', renderLabel);
    // 外部脚本改 innerHTML / value 后调用 sel._hlRefresh() 同步触发态
    sel._hlRefresh = () => { renderLabel(); if (picker?.wrap === wrap) buildMenu(); };

    renderLabel();
  }

  function enhanceSelects(root) {
    $$('select:not([data-native])', root || document).forEach(enhanceSelect);
  }
  window.hlEnhanceSelects = enhanceSelects;

  /* ------------------------------ 确认弹窗 ------------------------------ */
  // 浏览器负责嵌套弹窗的焦点和 Esc，每次只退出最上层。
  function createDialog(label, onClose) {
    const mask = document.createElement('dialog');
    mask.className = 'modal-mask';
    mask.setAttribute('aria-label', label);
    mask.addEventListener('close', () => {
      mask.remove();
      if (onClose) onClose(mask.returnValue);
    }, { once: true });
    document.body.appendChild(mask);
    return mask;
  }

  function hlConfirm(message, opts) {
    opts = opts || {};
    return new Promise((resolve) => {
      const danger = !!opts.danger;
      const title = opts.title || (danger ? '危险操作' : '请确认');
      const mask = createDialog(title, value => resolve(value === 'ok'));
      mask.setAttribute('role', 'alertdialog');
      mask.innerHTML =
        '<div class="modal' + (danger ? ' danger' : '') + '">' +
          '<div class="modal-title"><svg class="icon"><use href="#' + (danger ? 'i-triangle-alert' : 'i-circle-alert') + '"></use></svg>' + esc(title) + '</div>' +
          '<div class="modal-body">' + esc(message) + '</div>' +
          '<div class="modal-actions">' +
            '<button type="button" class="btn btn-ghost" data-act="cancel">' + esc(opts.cancelText || '取消') + '</button>' +
            '<button type="button" class="btn ' + (danger ? 'btn-danger' : 'btn-primary') + '" data-act="ok">' + esc(opts.okText || '确定') + '</button>' +
          '</div>' +
        '</div>';
      const done = (val) => mask.close(val ? 'ok' : 'cancel');
      mask.addEventListener('click', (e) => {
        if (e.target === mask) return done(false);
        const act = e.target.closest && e.target.closest('[data-act]');
        if (act) done(act.dataset.act === 'ok');
      });
      $('[data-act="' + (danger ? 'cancel' : 'ok') + '"]', mask).autofocus = true;
      mask.showModal();
    });
  }
  window.hlConfirm = hlConfirm;

  async function postJson(url, body) {
    const res = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-csrf-token': csrf, Accept: 'application/json' },
      body: JSON.stringify(body || {}),
    });
    let data = null;
    try { data = await res.json(); } catch (e) { data = { ok: false, error: '服务器返回异常（' + res.status + '）' }; }
    if (!res.ok && !data.error) data.error = '请求失败（' + res.status + '）';
    return data;
  }

  /* ============================ 记账表单 ============================ */
  function initTxnForm() {
    const form = $('#txn-form');
    if (!form) return;

    const typeInput = $('#f-type');
    const category = $('#f-category');
    const more = $('#extraTrigger');
    const extra = $('#extraTypes');
    const categoryLabel = $('#cat-hint');
    const catSearch = $('#catSearch');
    // 沿用同一组分类按钮，避免搜索结果和表单实际提交的分类不一致。
    function filterCats(section, value) {
      const query = value.trim().toLowerCase();
      const parent = $('.cat-parent[aria-pressed=true]', section);
      section.classList.toggle('finding', !!query);
      let matches = 0;
      for (const group of $$('.cat-group', section)) {
        const items = $$('.cat-item', group);
        for (const item of items) item.hidden = !item.dataset.path.toLowerCase().includes(query);
        group.hidden = query ? items.every(item => item.hidden) : parent?.dataset.target !== group.id;
        if (!group.hidden) matches++;
      }
      $('#catEmpty').hidden = !query || !!matches;
    }
    function clearCatSearch() {
      if (!catSearch.value) return;
      catSearch.value = '';
      filterCats($('.cat-section:not(.hidden)', form), '');
    }
    catSearch.addEventListener('input', () => filterCats($('.cat-section:not(.hidden)', form), catSearch.value));
    catSearch.addEventListener('keydown', e => {
      if (e.isComposing) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        clearCatSearch();
      } else if (e.key === 'Enter') {
        e.preventDefault();
        if (catSearch.value.trim()) {
          const first = $('.cat-section.finding .cat-item:not([hidden])', form);
          first?.click();
          first?.focus();
        }
      }
    });
    const types = $$('[data-type]', form);
    const accountLabels = {
      expense: '支付账户', income: '收款账户', transfer: '从账户', lend: '从哪个账户借出',
      borrow: '收到哪个账户', repay_receive: '收款账户', repay_pay: '付款账户',
      invest_buy: '付款账户', invest_sell: '收款账户',
    };

    function toggleExtra(open) {
      more.setAttribute('aria-expanded', String(open));
      extra.hidden = !open;
    }
    more.addEventListener('click', () => toggleExtra(extra.hidden));
    function applyType(type) {
      const changed = typeInput.value !== type;
      if (changed) clearCatSearch();
      typeInput.value = type;
      const selected = types.find(button => button.dataset.type === type);
      types.forEach(button => {
        button.classList.toggle('active', button === selected);
        button.setAttribute('aria-pressed', String(button === selected));
      });
      const extended = selected && extra.contains(selected);
      more.classList.toggle('active', !!extended);
      $('span', more).textContent = extended ? selected.textContent : '更多';
      toggleExtra(false);
      $('#acc-label').textContent = accountLabels[type] || '账户';
      $$('[data-for-type]', form).forEach(el => {
        el.classList.toggle('hidden', !el.dataset.forType.split(',').includes(type));
      });
      const noCategory = type === 'transfer' || type === 'adjust';
      $('#f-cat-wrap').classList.toggle('hidden', noCategory);
      const kind = type === 'income' ? 'income' : 'expense';
      $$('.cat-section', form).forEach(section => {
        section.classList.toggle('hidden', section.dataset.catKind !== kind);
      });
      const chosen = $('.cat-section:not(.hidden) .cat-item.selected', form);
      if (changed) category.value = !noCategory && chosen ? chosen.dataset.id : '';
      if (chosen || changed) categoryLabel.textContent = chosen ? chosen.dataset.path : '未选择';
    }
    types.forEach(button => button.addEventListener('click', () => applyType(button.dataset.type)));
    applyType(typeInput.value);

    // 每种收支类型各自记住已选分类。浏览一级分类时不会提交新的值。
    $$('.cat-section', form).forEach(section => {
      const parents = $$('.cat-parent', section);
      const groups = $$('.cat-group', section);
      const selected = $('.cat-item.selected', section);
      function showGroup(id) {
        parents.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.target === id)));
        groups.forEach(group => { group.hidden = group.id !== id; });
      }
      if (parents.length) {
        showGroup(selected ? selected.closest('.cat-group').id : parents[0].dataset.target);
        const current = $('.cat-parent[aria-pressed="true"]', section);
        const rail = $('.category-tabs', section);
        rail.scrollTop = current.offsetTop - rail.offsetTop;
        rail.scrollLeft = current.offsetLeft - rail.offsetLeft;
      }
      parents.forEach(button => button.addEventListener('click', e => {
        showGroup(button.dataset.target);
        const rail = button.parentElement;
        if (rail.scrollWidth <= rail.clientWidth) return;
        const delta = button.getBoundingClientRect().left - rail.getBoundingClientRect().left;
        const motion = e.detail && !matchMedia('(prefers-reduced-motion: reduce)').matches;
        rail.scrollBy({ left: delta + (button.offsetWidth - rail.clientWidth) / 2, behavior: motion ? 'smooth' : 'instant' });
      }));
      $$('.cat-item', section).forEach(item => item.addEventListener('click', event => {
        event.preventDefault();
        category.value = item.dataset.id;
        $$('.cat-item', section).forEach(other => {
          other.classList.toggle('selected', other === item);
          other.setAttribute('aria-pressed', String(other === item));
        });
        categoryLabel.textContent = item.dataset.path;
        if (catSearch.value) {
          showGroup(item.closest('.cat-group').id);
          clearCatSearch();
          const current = $('.cat-parent[aria-pressed=true]', section);
          const tabs = current.parentElement;
          tabs.scrollTop = current.offsetTop - tabs.offsetTop;
          tabs.scrollLeft = current.offsetLeft - tabs.offsetLeft;
          item.scrollIntoView({ block: 'nearest' });
        }
      }));
    });

    // 分账行
    const splitWrap = $('#split-rows');
    const addSplit = $('#add-split');
    function bindSplitRow(row) {
      const del = $('.del-split', row);
      if (del) del.addEventListener('click', () => row.remove());
    }
    $$('.split-row', splitWrap).forEach(bindSplitRow);
    if (addSplit && splitWrap) {
      addSplit.addEventListener('click', (e) => {
        e.preventDefault();
        const row = document.createElement('div');
        row.className = 'row split-row mb8';
        row.innerHTML = '<input type="text" name="split_name" placeholder="成员" style="flex:1">' +
          '<input type="text" name="split_amount" placeholder="金额" inputmode="decimal" style="flex:1">' +
          '<button type="button" class="btn btn-sm btn-ghost del-split">✕</button>';
        splitWrap.appendChild(row);
        bindSplitRow(row);
      });
    }

    // 一键均摊
    const avgBtn = $('#split-average');
    if (avgBtn) {
      avgBtn.addEventListener('click', (e) => {
        e.preventDefault();
        const total = Math.round(parseFloat(($('#f-amount') || {}).value || 0) * 100);
        const rows = $$('.split-row', splitWrap);
        if (!rows.length || !total) return toast('请先填写金额并添加成员', 'warn');
        const per = Math.floor(total / rows.length);
        let rest = total - per * rows.length;
        rows.forEach((r) => {
          const inp = $('input[name="split_amount"]', r);
          if (inp) { const v = per + (rest > 0 ? 1 : 0); if (rest > 0) rest--; inp.value = (v / 100).toFixed(2); }
        });
      });
    }

    // 金额输入：只允许数字
    const amt = $('#f-amount');
    if (amt) {
      amt.addEventListener('input', () => { amt.value = amt.value.replace(/[^\d.]/g, ''); });
      if (!amt.value && document.activeElement === document.body && matchMedia('(pointer: fine)').matches) {
        amt.focus({ preventScroll: true });
      }
    }

    // 从浏览器的返回缓存恢复表单时，解除先前的提交锁。
    const submit = $('#submit-btn');
    const submitLabel = submit?.textContent;
    window.addEventListener('pageshow', e => {
      if (e.persisted && submit) { submit.disabled = false; submit.textContent = submitLabel; }
    });
    // 提交防重复
    form.addEventListener('submit', () => {
      if (submit) { submit.disabled = true; submit.textContent = '保存中…'; }
    });
  }

  /* ============================ AI 截图记账 ============================ */
  function initAiPage() {
    const zone = $('#ai-dropzone');
    if (!zone) return;

    const input = $('#ai-file');
    const thumbs = $('#ai-thumbs');
    const state = { images: [] }; // {dataUrl, name}
    let lastScanIds = [];

    function renderThumbs() {
      thumbs.innerHTML = state.images.map((img, i) =>
        '<div class="thumb"><img src="' + img.dataUrl + '" alt=""><button type="button" data-i="' + i + '">✕</button></div>'
      ).join('');
      $$('button[data-i]', thumbs).forEach((b) => b.addEventListener('click', () => {
        state.images.splice(Number(b.dataset.i), 1);
        renderThumbs();
      }));
      const btn = $('#ai-scan-btn');
      if (btn) btn.disabled = state.images.length === 0 && !($('#ai-text') || {}).value.trim();
    }

    async function addFiles(files) {
      for (const f of Array.prototype.slice.call(files)) {
        if (!/^image\//.test(f.type)) { toast('只支持图片文件：' + f.name, 'warn'); continue; }
        if (f.size > 8 * 1024 * 1024) { toast('图片请小于 8MB：' + f.name, 'warn'); continue; }
        if (state.images.length >= 6) { toast('一次最多 6 张截图', 'warn'); break; }
        try { state.images.push({ dataUrl: await fileToDataUrl(f), name: f.name }); } catch (e) { toast(e.message, 'error'); }
      }
      renderThumbs();
    }

    zone.addEventListener('click', () => input && input.click());
    if (input) input.addEventListener('change', () => { addFiles(input.files); input.value = ''; });
    ['dragenter', 'dragover'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.add('dragover'); }));
    ['dragleave', 'drop'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.remove('dragover'); }));
    zone.addEventListener('drop', (e) => { if (e.dataTransfer && e.dataTransfer.files) addFiles(e.dataTransfer.files); });

    // 支持直接 Ctrl+V 粘贴截图
    document.addEventListener('paste', (e) => {
      if (!e.clipboardData) return;
      const items = Array.prototype.slice.call(e.clipboardData.items || []);
      const files = items.filter((it) => it.kind === 'file').map((it) => it.getAsFile()).filter(Boolean);
      if (files.length) { addFiles(files); toast('已粘贴 ' + files.length + ' 张截图'); }
    });

    const textEl = $('#ai-text');
    if (textEl) textEl.addEventListener('input', renderThumbs);

    const scanBtn = $('#ai-scan-btn');
    const resultBox = $('#ai-result');

    if (scanBtn) {
      scanBtn.addEventListener('click', async () => {
        const text = (textEl && textEl.value.trim()) || '';
        if (!state.images.length && !text) return toast('请上传截图或输入账单文字', 'warn');
        scanBtn.disabled = true;
        const oldLabel = scanBtn.textContent;
        scanBtn.textContent = '识别中…';
        resultBox.innerHTML = '<div class="card"><div class="row"><span class="muted">AI 正在识别账单，请稍候…</span></div></div>';
        try {
          const data = await postJson('/api/ai/scan', { images: state.images, text });
          if (!data.ok) throw new Error(data.error || '识别失败');
          lastScanIds = (data.images || []).map((i) => i.id);
          renderDrafts(data);
        } catch (e) {
          resultBox.innerHTML = '<div class="flash error">识别失败：' + esc(e.message) + '</div>';
        } finally {
          scanBtn.disabled = false;
          scanBtn.textContent = oldLabel;
        }
      });
    }

    function renderDrafts(data) {
      const engines = { llm: 'AI 视觉模型', rule: '内置规则引擎' };
      let html = '';
      html += '<div class="row between mb12"><h2>识别结果（' + data.items.length + ' 笔）</h2>' +
        '<span class="chip primary">' + esc(engines[data.engine] || data.engine) + (data.model ? ' · ' + esc(data.model) : '') + '</span></div>';
      (data.warnings || []).forEach((w) => { html += '<div class="flash warn">' + esc(w) + '</div>'; });
      if (!data.items.length) {
        html += '<div class="card"><div class="empty"><span class="big">🤔</span>没有识别出可记账的交易<br><span class="small">可以换个更清晰的截图，或直接手动输入账单文字</span></div></div>';
        resultBox.innerHTML = html;
        return;
      }
      html += '<form id="ai-confirm-form">';
      data.items.forEach((it, i) => {
        const conf = Number(it.confidence) || 0;
        const cls = conf >= 0.8 ? 'high' : conf >= 0.5 ? 'mid' : 'low';
        html += '<div class="draft" data-i="' + i + '">' +
          '<div class="draft-head">' +
            '<span class="chip ' + (it.type === 'income' ? 'income' : 'expense') + '">' + (it.type === 'income' ? '收入' : it.type === 'transfer' ? '转账' : '支出') + '</span>' +
            '<span class="chip">' + esc(it.category_path) + '</span>' +
            '<span class="confidence ' + cls + '">把握 ' + Math.round(conf * 100) + '%</span>' +
            '<span class="spacer"></span>' +
            '<button type="button" class="btn btn-sm btn-ghost draft-del">删除</button>' +
          '</div>' +
          '<div class="draft-grid">' +
            '<div class="field"><label>金额</label><input type="text" inputmode="decimal" class="d-amount" value="' + (it.amount_cents / 100).toFixed(2) + '"></div>' +
            '<div class="field"><label>日期</label><input type="date" class="d-date" value="' + esc(it.txn_date) + '"></div>' +
            '<div class="field d-type-wrap"><label>类型</label><select class="d-type">' +
              ['expense', 'income', 'transfer'].map((t) => '<option value="' + t + '"' + (t === it.type ? ' selected' : '') + '>' + ({ expense: '支出', income: '收入', transfer: '转账' }[t]) + '</option>').join('') +
            '</select></div>' +
            '<div class="field"><label>分类</label><select class="d-category"></select></div>' +
            '<div class="field"><label>账户</label><select class="d-account"></select></div>' +
            '<div class="field"><label>商家 / 备注</label><input type="text" class="d-note" value="' + esc((it.merchant || '') + (it.note && it.note !== it.merchant ? ' ' + it.note : '')) + '"></div>' +
          '</div>' +
        '</div>';
      });
      html += '<div class="row mt16"><button type="submit" class="btn btn-primary btn-lg" id="ai-save">确认并保存 ' + data.items.length + ' 笔</button>' +
        '<button type="button" class="btn btn-ghost" id="ai-clear">清空重来</button>' +
        '<span class="muted small" id="ai-save-hint"></span></div></form>';
      resultBox.innerHTML = html;

      // 填充下拉
      const cfg = window.__AI_FORM__ || { categories: [], accounts: [] };
      $$('.draft', resultBox).forEach((card) => {
        const it = data.items[Number(card.dataset.i)];
        const catSel = $('.d-category', card);
        const accSel = $('.d-account', card);
        const kind = it.type === 'income' ? 'income' : 'expense';
        catSel.innerHTML = '<option value="">未分类</option>' + cfg.categories
          .filter((c) => c.kind === kind)
          .map((c) => '<option value="' + c.id + '"' + (Number(c.id) === Number(it.category_id) ? ' selected' : '') + '>' + esc(c.path) + '</option>').join('');
        accSel.innerHTML = '<option value="">未指定</option>' + cfg.accounts
          .map((a) => '<option value="' + a.id + '"' + (Number(a.id) === Number(it.account_id) ? ' selected' : '') + '>' + esc(a.icon + ' ' + a.name) + '</option>').join('');
        // 切换类型时联动分类
        $('.d-type', card).addEventListener('change', (e) => {
          const k = e.target.value === 'income' ? 'income' : 'expense';
          catSel.innerHTML = '<option value="">未分类</option>' + cfg.categories.filter((c) => c.kind === k)
            .map((c) => '<option value="' + c.id + '">' + esc(c.path) + '</option>').join('');
          if (catSel._hlRefresh) catSel._hlRefresh();
        });
        $('.draft-del', card).addEventListener('click', () => card.remove());
      });
      if (window.hlEnhanceSelects) window.hlEnhanceSelects(resultBox);

      const clearBtn = $('#ai-clear');
      if (clearBtn) clearBtn.addEventListener('click', () => {
        resultBox.innerHTML = '';
        state.images = [];
        thumbs.innerHTML = '';
        if (textEl) textEl.value = '';
      });

      const confirmForm = $('#ai-confirm-form');
      confirmForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const items = $$('.draft', resultBox).map((card) => ({
          type: $('.d-type', card).value,
          amount_cents: Math.round(parseFloat($('.d-amount', card).value || '0') * 100),
          txn_date: $('.d-date', card).value,
          category_id: $('.d-category', card).value || null,
          account_id: $('.d-account', card).value || null,
          note: $('.d-note', card).value,
          merchant: $('.d-note', card).value,
        })).filter((it) => it.amount_cents > 0);
        if (!items.length) return toast('请至少保留一笔有效金额', 'warn');
        const saveBtn = $('#ai-save');
        saveBtn.disabled = true;
        saveBtn.textContent = '保存中…';
        const res = await postJson('/api/ai/confirm', { items, image_ids: lastScanIds, source: 'ai_screenshot' });
        if (res.ok) {
          toast('已保存 ' + res.created + ' 笔' + (res.errors && res.errors.length ? '，' + res.errors.length + ' 笔失败' : ''), 'success');
          if (res.errors && res.errors.length) $('#ai-save-hint').textContent = res.errors.join('；');
          setTimeout(() => { window.location.href = '/transactions'; }, 800);
        } else {
          toast('保存失败：' + (res.error || (res.errors || []).join('；')), 'error');
          saveBtn.disabled = false;
          saveBtn.textContent = '确认并保存';
        }
      });
    }

    // 文本快速记账
    const quickBtn = $('#ai-text-quick');
    if (quickBtn) {
      quickBtn.addEventListener('click', async () => {
        const text = ($('#ai-quick-text') || {}).value || '';
        if (!text.trim()) return toast('请输入内容', 'warn');
        quickBtn.disabled = true;
        const res = await postJson('/api/ai/text', { text });
        quickBtn.disabled = false;
        if (!res.ok) return toast('识别失败：' + res.error, 'error');
        resultBox.innerHTML = '';
        (res.warnings || []).forEach((w) => toast(w, 'warn'));
        if (!res.items.length) return toast('没能识别出金额，请换个说法，例如「午饭 35 元 支付宝」', 'warn');
        const single = res.items[0];
        const url = '/transactions/new?type=' + encodeURIComponent(single.type) +
          '&amount=' + encodeURIComponent((single.amount_cents / 100).toFixed(2)) +
          '&date=' + encodeURIComponent(single.txn_date) +
          (single.category_id ? '&category_id=' + single.category_id : '') +
          (single.account_id ? '&account_id=' + single.account_id : '') +
          '&note=' + encodeURIComponent(single.note || single.merchant || '') + '&from_ai=1';
        if (res.items.length === 1) { window.location.href = url; return; }
        // 多笔：走草稿确认
        lastScanIds = [];
        renderDrafts({ items: res.items, engine: res.engine, warnings: res.warnings || [] });
      });
    }

    renderThumbs();
  }

  /* ============================ 账单导入 ============================ */
  function initImportPage() {
    const zone = $('#import-dropzone');
    if (!zone) return;
    const input = $('#import-file');
    const preview = $('#import-preview');
    const state = { token: null };

    async function handle(file) {
      if (!file) return;
      if (file.size > 20 * 1024 * 1024) return toast('文件请小于 20MB', 'warn');
      preview.innerHTML = '<div class="card"><span class="muted">正在解析账单文件…</span></div>';
      try {
        const dataUrl = await fileToDataUrl(file);
        const res = await postJson('/api/import/preview', { dataUrl, fileName: file.name });
        if (!res.ok) throw new Error(res.error);
        state.token = res.token;
        renderPreview(res, file.name);
      } catch (e) {
        preview.innerHTML = '<div class="flash error">解析失败：' + esc(e.message) + '</div>';
      }
    }

    function renderPreview(res, fileName) {
      let html = '<div class="card">';
      html += '<div class="card-head"><h2>解析结果</h2><span class="chip primary">' + esc(res.sourceLabel) + '</span>' +
        '<span class="chip">' + (res.encoding === 'xlsx' ? 'Excel 文件' : '编码 ' + esc(res.encoding)) + '</span><span class="chip">共 ' + res.count + ' 条</span></div>';
      html += '<div class="grid grid-4 mb16">' +
        '<div class="stat"><div class="label">支出合计</div><div class="value amount expense">' + money(res.stat.expense) + '</div></div>' +
        '<div class="stat"><div class="label">收入合计</div><div class="value amount income">' + money(res.stat.income) + '</div></div>' +
        '<div class="stat"><div class="label">转账合计</div><div class="value amount neutral">' + money(res.stat.transfer) + '</div></div>' +
        '<div class="stat"><div class="label">时间范围</div><div class="value tiny" style="font-size:13px">' + esc(res.stat.minDate || '—') + '<br>' + esc(res.stat.maxDate || '—') + '</div></div>' +
      '</div>';
      if (res.skipped) html += '<div class="notice mb12">已自动跳过 ' + res.skipped + ' 条（交易关闭 / 已退款 / 失败）不参与导入的记录。</div>';
      html += '<div class="row mb12"><label class="check"><input type="checkbox" id="imp-auto-acc" checked> 自动创建缺失的支付账户</label>' +
        '<span class="spacer"></span>' +
        '<button class="btn btn-primary" id="imp-commit">确认导入 ' + res.count + ' 条</button></div>';
      html += '</div>';

      if (res.neutralCount) {
        html += '<div class="card">';
        html += '<div class="card-head"><h2>「不计收支」记录</h2><span class="chip">' + res.neutralCount + ' 条</span></div>';
        html += '<div class="notice mb12">提现、充值、零钱通转出等记录属于<b>账户之间搬钱</b>，导入后会记成转账、不计入收支统计。' +
          '默认不导入，若你的账户余额需要与账单对齐，可勾选下方选项一并导入。</div>';
        html += '<div class="row mb12"><label class="check"><input type="checkbox" id="imp-include-neutral"> 一并导入这 ' + res.neutralCount + ' 条「不计收支」记录（记作账户间转账）</label></div>';
        html += '<div class="scroll-x"><table class="table responsive"><thead><tr><th>日期</th><th class="num">金额</th><th>说明</th><th>账户</th></tr></thead><tbody>';
        res.neutralSample.forEach((r) => {
          html += '<tr><td class="nowrap">' + esc(r.txn_date) + '</td>' +
            '<td class="num amount neutral">' + money(r.amount_cents) + '</td>' +
            '<td>' + esc(r.merchant || r.note || '—') + '</td>' +
            '<td class="small muted">' + esc(r.guess_account || '—') + '</td></tr>';
        });
        html += '</tbody></table></div>';
        if (res.neutralCount > res.neutralSample.length) {
          html += '<p class="small muted mt8">仅预览前 ' + res.neutralSample.length + ' 条，导入时会包含全部 ' + res.neutralCount + ' 条。</p>';
        }
        html += '</div>';
      }

      html += '<div class="card">';
      html += '<div class="card-head"><h2>将导入的明细</h2><span class="muted small">记账本列可把某些记录改记到其他账本（如家庭共用支出记到家庭账本）</span></div>';
      html += '<div class="scroll-x"><table class="table responsive"><thead><tr><th>日期</th><th>类型</th><th class="num">金额</th><th>商家/说明</th><th>建议分类</th><th>账户</th><th>记账本</th></tr></thead><tbody>';
      const ledgerOpts = (selected) => (res.myLedgers || []).map((l) =>
        '<option value="' + l.id + '"' + (Number(selected) === l.id ? ' selected' : '') + '>' + esc(l.icon + ' ' + l.name) + '</option>'
      ).join('');
      const currentLedgerId = (res.myLedgers || []).find((l) => l.isCurrent)?.id;
      res.sample.forEach((r) => {
        html += '<tr><td class="nowrap">' + esc(r.txn_date) + '</td>' +
          '<td><span class="chip ' + (r.type === 'income' ? 'income' : r.type === 'transfer' ? '' : 'expense') + '">' + esc(r.type_label) + '</span></td>' +
          '<td class="num amount ' + (r.type === 'income' ? 'income' : 'expense') + '">' + money(r.amount_cents) + '</td>' +
          '<td>' + esc(r.merchant || r.note || '—') + '</td>' +
          '<td class="small muted">' + esc(r.guess_category || '—') + '</td>' +
          '<td class="small muted">' + esc(r.guess_account || '—') + '</td>' +
          '<td>' + (res.myLedgers && res.myLedgers.length > 1
            ? '<select class="imp-ledger" data-idx="' + r.idx + '">' + ledgerOpts(currentLedgerId) + '</select>'
            : '<span class="tiny muted">当前账本</span>') + '</td></tr>';
      });
      html += '</tbody></table></div>';
      if (res.count > 60) html += '<p class="small muted mt8">仅预览前 60 条，导入时会包含全部 ' + res.count + ' 条。</p>';
      html += '</div>';
      preview.innerHTML = html;
      if (window.hlEnhanceSelects) window.hlEnhanceSelects(preview);

      const neutralBox = $('#imp-include-neutral');
      if (neutralBox) {
        neutralBox.addEventListener('change', () => {
          const btn = $('#imp-commit');
          if (btn) btn.textContent = '确认导入 ' + (res.count + (neutralBox.checked ? res.neutralCount : 0)) + ' 条';
        });
      }

      $('#imp-commit').addEventListener('click', async () => {
        const btn = $('#imp-commit');
        btn.disabled = true; btn.textContent = '导入中…';
        // 收集逐条改记账本（index → ledgerId），只提交改过的
        const ledgerOverrides = {};
        $$('.imp-ledger').forEach((sel) => {
          const def = sel.querySelector('option[selected]') || sel.options[0];
          if (sel.value && (!def || Number(sel.value) !== Number(def.value))) ledgerOverrides[sel.dataset.idx] = Number(sel.value);
        });
        const r = await postJson('/api/import/commit', {
          token: state.token,
          auto_create_account: $('#imp-auto-acc').checked,
          include_neutral: !!($('#imp-include-neutral') && $('#imp-include-neutral').checked),
          ledger_overrides: ledgerOverrides,
        });
        if (r.ok) {
          toast('成功导入 ' + r.imported + ' 条，跳过重复 ' + r.skipped + ' 条', 'success');
          setTimeout(() => { window.location.href = '/transactions'; }, 900);
        } else {
          toast('导入失败：' + r.error, 'error');
          btn.disabled = false; btn.textContent = '重试导入';
        }
      });
    }

    zone.addEventListener('click', () => input && input.click());
    if (input) input.addEventListener('change', () => { handle(input.files[0]); input.value = ''; });
    ['dragenter', 'dragover'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.add('dragover'); }));
    ['dragleave', 'drop'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.remove('dragover'); }));
    zone.addEventListener('drop', (e) => { if (e.dataTransfer && e.dataTransfer.files[0]) handle(e.dataTransfer.files[0]); });
  }

  /* ============================ AI 设置测试 ============================ */
  function initSettings() {
    const testBtn = $('#ai-test-btn');
    if (testBtn) {
      testBtn.addEventListener('click', async () => {
        const out = $('#ai-test-result');
        testBtn.disabled = true;
        out.textContent = '正在测试连接…';
        out.className = 'notice info mt8';
        const res = await postJson('/api/ai/test', {
          base_url: ($('#ai-base-url') || {}).value,
          model: ($('#ai-model') || {}).value,
          api_key: ($('#ai-api-key') || {}).value,
        });
        testBtn.disabled = false;
        if (res.ok) { out.className = 'notice mt8'; out.textContent = '✅ 连接成功：' + (res.raw || ''); }
        else { out.className = 'notice warn mt8'; out.textContent = '❌ 连接失败：' + res.error; }
      });
    }

    /* 获取可用模型：读 /models → 下拉选择 → 联动「模型支持图片（视觉）」勾选 */
    const modelsBtn = $('#ai-models-btn');
    if (modelsBtn) {
      const sel = $('#ai-model-select');
      const modelInput = $('#ai-model');
      const out = $('#ai-models-result');
      const visionBox = $('input[name="ai.vision"]');

      modelsBtn.addEventListener('click', async () => {
        modelsBtn.disabled = true;
        out.className = 'notice info mt8';
        out.textContent = '正在读取该接口的模型列表…';
        const res = await postJson('/api/ai/models', {
          base_url: ($('#ai-base-url') || {}).value,
          api_key: ($('#ai-api-key') || {}).value,
        });
        modelsBtn.disabled = false;
        if (!res.ok) { out.className = 'notice warn mt8'; out.textContent = '❌ ' + res.error; return; }
        if (!res.models || !res.models.length) {
          out.className = 'notice warn mt8';
          out.textContent = '该接口没有返回任何模型，请手动填写模型名';
          return;
        }
        sel.textContent = '';
        const ph = document.createElement('option');
        ph.value = '';
        ph.textContent = '— 选择模型（共 ' + res.models.length + ' 个）—';
        sel.appendChild(ph);
        res.models.forEach((m) => {
          const o = document.createElement('option');
          o.value = m.id;
          o.textContent = m.id + (m.vision === true ? '  ✅ 可读图' : (m.vision === false ? '  （非对话模型）' : ''));
          if (m.vision === true) o.dataset.vision = '1';
          else if (m.vision === false) o.dataset.vision = '0';
          sel.appendChild(o);
        });
        sel.classList.remove('hidden');
        if (modelInput.value && res.models.some((m) => m.id === modelInput.value)) sel.value = modelInput.value;
        if (sel._hlRefresh) sel._hlRefresh(); // 动态填充后同步 hl-select 触发器标签
        out.className = 'notice mt8';
        out.textContent = '✅ 读到 ' + res.models.length + ' 个模型，请在下拉框中选择要用的那个';
      });

      sel.addEventListener('change', () => {
        const opt = sel.options[sel.selectedIndex];
        if (!opt || !opt.value) return;
        modelInput.value = opt.value;
        const v = opt.dataset.vision;
        let note = '（无法自动判断是否支持图片，请按模型说明勾选）';
        if (visionBox) {
          if (v === '1') { visionBox.checked = true; note = '（疑似支持图片，已自动勾选视觉）'; }
          else if (v === '0') { visionBox.checked = false; note = '（非对话/视觉模型，已取消视觉勾选）'; }
        }
        out.className = 'notice mt8';
        out.textContent = '已填入模型：' + opt.value + note + '。别忘了点「保存配置」生效。';
      });
    }
    // 恢复备份
    const restoreInput = $('#restore-file');
    if (restoreInput) {
      const pickBtn = $('#restore-pick');
      const nameEl = $('#restore-file-name');
      if (pickBtn) pickBtn.addEventListener('click', () => restoreInput.click());
      restoreInput.addEventListener('change', async () => {
        const f = restoreInput.files[0];
        if (nameEl) nameEl.textContent = f ? f.name : '未选择任何文件';
        if (!f) return;
        const okGo = await hlConfirm('确定要用该备份覆盖当前数据吗？\n当前数据会自动先备份一份，恢复完成后需重新登录。', { danger: true, okText: '覆盖恢复', title: '恢复备份' });
        if (!okGo) { restoreInput.value = ''; return; }
        const dataUrl = await fileToDataUrl(f);
        const res = await postJson('/backup/restore', { dataUrl });
        toast(res.ok ? (res.message || '恢复完成') : '失败：' + (res.error || '未知错误'), res.ok ? 'success' : 'error');
        restoreInput.value = '';
        if (nameEl) nameEl.textContent = '未选择任何文件';
        // 恢复替换了整个数据库（含 sessions 表），需要重新登录
        setTimeout(() => { window.location.href = '/login'; }, 1800);
      });
    }
  }

  /* ============================ 批量选择 ============================ */
  function initBulk() {
    const master = $('#bulk-all');
    const boxes = $$('.bulk-item');
    if (!master || !boxes.length) return;
    const bar = $('#bulk-bar');
    $('[name="tag"]', bar).addEventListener('keydown', e => {
      if (e.key === 'Enter' && !e.isComposing && e.keyCode !== 229) {
        e.preventDefault();
        $('button[value="tag"]', bar).click();
      }
    });
    const toggle = $('#bulk-toggle');
    function expand(value) {
      toggle.setAttribute('aria-expanded', String(value));
    }
    toggle.addEventListener('click', () => expand(toggle.getAttribute('aria-expanded') !== 'true'));
    bar.addEventListener('keydown', e => {
      if (e.key === 'Escape' && !e.defaultPrevented && !picker && toggle.offsetWidth) {
        expand(false);
        toggle.focus();
      }
    });
    $('#bulk-cancel').addEventListener('click', () => {
      master.checked = false;
      master.dispatchEvent(new Event('change'));
    });
    master.addEventListener('change', () => {
      boxes.forEach((b) => { b.checked = master.checked; });
      update();
    });
    // 「全选本日」：勾选该日期组内的全部交易
    $$('.bulk-all-day').forEach((dayBox) => {
      dayBox.addEventListener('change', () => {
        const day = dayBox.closest('.txn-day');
        if (!day) return;
        $$('.bulk-item', day).forEach((b) => { b.checked = dayBox.checked; });
        update();
      });
    });
    boxes.forEach((b) => b.addEventListener('change', update));
    function update() {
      const liveBoxes = $$('.bulk-item'); // 行可能被单笔删除移除，实时收集
      const n = liveBoxes.filter((b) => b.checked).length;
      if (bar) {
        bar.classList.toggle('hidden', n === 0);
        if (!n) expand(false);
        const cnt = $('#bulk-count');
        if (cnt) cnt.textContent = n;
      }
      $$('.bulk-all-day').forEach(dayBox => {
        const day = dayBox.closest('.txn-day');
        const count = $$('.bulk-item', day).length;
        const checked = $$('.bulk-item:checked', day).length;
        dayBox.checked = count > 0 && count === checked;
        dayBox.indeterminate = checked > 0 && checked < count;
      });
      master.indeterminate = n > 0 && n < liveBoxes.length;
      master.checked = n === liveBoxes.length && n > 0;
    }
    update();
  }

  /* ============================ 确认危险操作 ============================ */
  function initConfirm() {
    $$('form[data-confirm]').forEach((f) => {
      f.addEventListener('submit', (e) => {
        if (f._confirmPass) { f._confirmPass = false; return; }
        e.preventDefault();
        const bulk = f.id === 'bulk-form' && e.submitter;
        const msg = bulk ? '确认对选中的 ' + $('#bulk-count').textContent + ' 笔账单执行「' +
          e.submitter.textContent.trim().replace(/^应用$/, '更改分类') + '」？' : f.dataset.confirm || '确定执行该操作？';
        const danger = /删除|清空|吊销|重置|⚠️|覆盖/.test(msg);
        hlConfirm(msg, { danger }).then((ok) => {
          if (!ok) return;
          f._confirmPass = true;
          if (e.submitter) f.requestSubmit(e.submitter); else f.requestSubmit();
        });
      });
    });
  }

  /* ============================ 图片灯箱 ============================ */
  /* ==================== 图表悬浮金额提示（报表柱状/折线） ==================== */
  function initChartTips() {
    let tip = null;
    const ensure = () => {
      if (tip) return tip;
      tip = document.createElement('div');
      tip.className = 'chart-tip';
      document.body.appendChild(tip);
      return tip;
    };
    // 委托：SVG 内 [data-tip] 元素（barChart 柱子 / lineChart 捕捉点）
    document.addEventListener('mouseover', (e) => {
      const el = e.target.closest && e.target.closest('[data-tip]');
      if (!el || !el.closest('svg')) return;
      const t = ensure();
      t.textContent = el.getAttribute('data-tip');
      t.classList.add('show');
      move(e);
    });
    const move = (e) => {
      if (!tip || !tip.classList.contains('show')) return;
      const pad = 12;
      const r = tip.getBoundingClientRect();
      let x = e.clientX + pad, y = e.clientY - r.height - 8;
      if (x + r.width > innerWidth - 6) x = e.clientX - r.width - pad;
      if (y < 6) y = e.clientY + pad + 4;
      tip.style.left = x + 'px';
      tip.style.top = y + 'px';
    };
    document.addEventListener('mousemove', move);
    document.addEventListener('mouseout', (e) => {
      const el = e.target.closest && e.target.closest('[data-tip]');
      if (el && tip) tip.classList.remove('show');
    });
  }

  function initLightbox() {
    const imgs = $$('[data-zoom]');
    if (!imgs.length) return;
    imgs.forEach((img) => img.addEventListener('click', () => openZoom(img.dataset.zoom || img.src)));
  }

  /** 大图查看（列表附件与详情弹窗共用） */
  function openZoom(src) {
    const mask = createDialog('附件大图');
    mask.classList.add('zoom-mask');
    const big = document.createElement('img');
    big.src = src;
    big.style.cssText = 'max-width:96vw;max-height:92vh;border-radius:10px;box-shadow:0 20px 60px rgba(0,0,0,.5)';
    mask.appendChild(big);
    mask.addEventListener('click', () => mask.close());
    mask.showModal();
  }

  /* ============================ 交易详情弹窗（点列表行） ============================ */
  const TXN_SOURCE_LABEL = { manual: '手动', ai_screenshot: 'AI 截图', ai_text: 'AI 文本', import: '导入', recurring: '周期账单', subscription: '订阅' };
  const fmtCents = (c) => (Number(c) / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

  function showTxnDetail(origin) {
    if ($('dialog[open]')) return;
    // 只沿着当前列表已显示的行翻看，保持原筛选与页码。
    const list = origin.closest('.txn-day')?.parentElement || document;
    const rows = $$('.txn[data-txn-id]', list).filter(row => row.getClientRects().length);
    let index = rows.indexOf(origin);
    if (index < 0) return;
    const mask = createDialog('账单详情');
    mask.innerHTML =
      '<div class="modal txn-detail">' +
        '<div class="detail-bar">' +
          '<div class="detail-pager" ' + (rows.length === 1 ? 'hidden' : '') + '>' +
            '<button type="button" data-act="prev" aria-label="上一笔" title="上一笔 ←"><svg class="icon"><use href="#i-chevron-left"></use></svg></button>' +
            '<span class="detail-pos"></span>' +
            '<button type="button" data-act="next" aria-label="下一笔" title="下一笔 →"><svg class="icon"><use href="#i-chevron-right"></use></svg></button>' +
          '</div>' +
          '<button type="button" data-act="close" aria-label="关闭详情" title="关闭详情" autofocus><svg class="icon"><use href="#i-x"></use></svg></button>' +
        '</div>' +
        '<div class="detail-focus" aria-live="polite"></div>' +
        '<div class="modal-body"></div>' +
        '<div class="modal-actions" hidden></div>' +
      '</div>';
    const prev = $('[data-act=prev]', mask);
    const next = $('[data-act=next]', mask);
    const heading = $('.detail-focus', mask);
    const body = $('.modal-body', mask);
    const actions = $('.modal-actions', mask);
    const lifetime = new AbortController();
    mask.addEventListener('close', () => lifetime.abort(), { once: true });
    mask.showModal();

    async function load(target) {
      const row = rows[target];
      if (!row || mask.hasAttribute('aria-busy')) return;
      const id = row.dataset.txnId;
      mask.setAttribute('aria-busy', 'true');
      if (!heading.textContent) heading.textContent = '正在加载账单…';
      try {
        const response = await fetch('/transactions/' + id + '/json', {
          headers: { Accept: 'application/json' }, signal: lifetime.signal
        });
        const data = await response.json();
        if (!mask.open) return;
        if (!data.ok || String(data.txn?.id) !== id) throw new Error('加载失败');
        const t = data.txn;
        const fields = [];
        const kv = (k, v) => fields.push('<div class="kv"><span class="k">' + k + '</span><span class="v">' + v + '</span></div>');
        kv('日期', esc(t.txn_date) + ' · ' + esc(t.type_label));
        if (t.type !== 'transfer') kv('分类', esc(t.category_path || '—'));
        kv('账户', (t.type === 'transfer' || t.type === 'invest_buy' || t.type === 'invest_sell')
          ? esc((t.account_name || '—') + ' → ' + (t.to_account_name || '—'))
          : esc(t.account_name || '未指定账户'));
        if (t.member_name) kv('成员', esc(t.member_name));
        if (t.merchant) kv('商家', esc(t.merchant));
        if (t.note) kv('备注', esc(t.note));
        if (t.tag_names) kv('标签', t.tag_names.split(/\s+/).filter(Boolean).map((s) => '<span class="tag-pill">' + esc(s) + '</span>').join(' '));
        if (t.currency !== 'CNY') kv('原币金额', fmtCents(t.amount_cents) + ' ' + esc(t.currency) + ' × ' + (Number(t.rate) || 1) + ' ≈ ' + fmtCents(t.amount_base_cents) + ' CNY');
        if (t.is_reimbursable) kv('报销', t.reimbursed_at ? '已报销（' + esc(t.reimbursed_at) + '）' : '待报销');
        kv('状态', t.status === 'pending' ? '待确认' : '已确认');
        kv('来源', TXN_SOURCE_LABEL[t.source] || esc(t.source || '—'));
        kv('创建时间', esc(String(t.created_at || '').replace('T', ' ').slice(0, 16)));

        const signCls = t.type === 'adjust' ? 'neutral' : (t.is_income ? 'income' : (t.is_expense ? 'expense' : 'neutral'));
        const sign = t.type === 'adjust' ? '' : (t.is_income ? '+' : (t.is_expense ? '−' : ''));
        const atts = (data.attachments || []).map((a) =>
          '<figure><img data-zoom src="' + esc(a.url) + '" alt="' + esc(a.file_name) + '" loading="lazy"></figure>'
        ).join('');


        const canWrite = !!$('[data-del-txn]', row);
        actions.hidden = !canWrite;
        actions.innerHTML = canWrite ?
          '<button type="button" class="btn btn-ghost" style="color:var(--expense)" data-act="del">删除</button>' +
          '<a class="btn btn-primary" data-act="edit" href="/transactions/' + id + '/edit">编辑</a>' : '';
        heading.innerHTML =
          '<div class="modal-title">' + esc(t.category_icon || t.type_icon) + ' ' + esc(t.type === 'transfer' ? '转账' : (t.category_name || t.type_label)) + '</div>' +
          '<div class="txn-detail-amt amount ' + signCls + '">' + sign + fmtCents(t.amount_cents) + (t.currency !== 'CNY' ? ' <span class="tiny muted">' + esc(t.currency) + '</span>' : '') + '</div>';
        body.innerHTML = fields.join('') + (atts ? '<div class="txn-detail-att tiny muted">附件（点击放大）</div><div class="gallery txn-detail-gallery">' + atts + '</div>' : '');
        body.scrollTop = 0;
        if (target !== index && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
          const start = { transform: 'translateX(' + (target > index ? 12 : -12) + 'px)', opacity: .35 };
          for (const node of [heading, body]) node.animate([start, { transform: 'none', opacity: 1 }], { duration: 170, easing: 'ease-out' });
        }
        index = target;
        $('.detail-pos', mask).textContent = (index + 1) + ' / ' + rows.length;
        prev.disabled = index === 0;
        next.disabled = index === rows.length - 1;
        if (document.activeElement === document.body) $('[data-act=close]', mask).focus();
      } catch {
        if (mask.open) {
          if (!body.childElementCount) mask.close();
          toast('账单加载失败，请重试', 'error');
        }
      } finally {
        mask.removeAttribute('aria-busy');
      }
    }
    mask.addEventListener('keydown', e => {
      if (e.altKey || e.ctrlKey || e.metaKey || e.shiftKey || e.isComposing) return;
      if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
      e.preventDefault();
      load(index + (e.key === 'ArrowLeft' ? -1 : 1));
    });
    mask.addEventListener('click', async e => {
      const action = e.target.closest('[data-act]')?.dataset.act;
      if (e.target === mask || action === 'close') return mask.close();
      if (mask.hasAttribute('aria-busy')) { e.preventDefault(); return; }
      const img = e.target.closest('[data-zoom]');
      if (img) return openZoom(img.currentSrc || img.src);
      if (action === 'prev') return load(index - 1);
      if (action === 'next') return load(index + 1);
      if (action === 'del' && !actions.hidden) await deleteTxn(rows[index].dataset.txnId);
    });
    load(index);
  }

  function initTxnDetail() {
    // 委托：任何页面（明细/总览/搜索/账户）的 .txn 行点击都弹详情；行内链接与按钮不受影响
    document.addEventListener('click', (e) => {
      if (e.target.closest('a, button, input, select, textarea, label')) return;
      const row = e.target.closest('.txn[data-txn-id]');
      if (row) {
        row.focus({ preventScroll: true });
        showTxnDetail(row);
      }
    });
    document.addEventListener('keydown', e => {
      if ((e.key === 'Enter' || e.key === ' ') && e.target.matches('.txn[data-txn-id]')) {
        e.preventDefault();
        if (!e.repeat) showTxnDetail(e.target);
      }
    });
  }

  /* ============================ 列表页快捷操作 ============================ */
  async function deleteTxn(id) {
    if (!(await hlConfirm('删除这笔记录？', { danger: true, okText: '删除' }))) return;
    try {
      const res = await postJson('/transactions/' + id + '/delete', { _json: '1' });
      if (res.ok) {
        // 账本余额、分类占比、分页与当日小计均由服务端计算，不能只移除当前行。
        window.location.reload();
        return;
      }
      toast(res.error || '删除失败', 'error');
    } catch { toast('未能确认删除结果，请刷新后核对', 'error'); }
  }

  function initListActions() {
    $$('[data-del-txn]').forEach((btn) => {
      btn.addEventListener('click', async (e) => {
        e.preventDefault();
        await deleteTxn(btn.dataset.delTxn);
      });
    });
  }

  /* ============================ 币种符号联动 ============================ */
  /* 记一笔表单切换币种时，金额前缀符号同步（¥/$/€…），避免"USD 金额前挂 ¥"的错位感 */
  function initCurrencySymbol() {
    const curSel = $('#f-currency');
    if (!curSel) return;
    const SYM = { CNY: '¥', USD: '$', EUR: '€', GBP: '£', JPY: '¥', HKD: 'HK$', KRW: '₩', SGD: 'S$', AUD: 'A$', CAD: 'C$', TWD: 'NT$' };
    const apply = () => { const el = $('#cur-symbol'); if (el) el.textContent = SYM[curSel.value] || '¤'; };
    curSel.addEventListener('change', apply);
    apply();
  }

  /* ============================ 数字输入美化 ============================ */
  function initNumberInputs() {
    $$('input[inputmode="decimal"]').forEach((inp) => {
      inp.addEventListener('blur', () => {
        const v = parseFloat(inp.value);
        if (!isNaN(v) && inp.dataset.fixed !== '0') inp.value = v.toFixed(2);
      });
    });
  }

  /* ==================== 自定义日期选择器（全端统一，风格对齐 hl-select） ==================== */
  const DATE_DOW = ['一', '二', '三', '四', '五', '六', '日'];
  const pad2 = (n) => String(n).padStart(2, '0');

  function initDatePickers() {
    // 注意是 $$（全部）：此前误写成 $（单个），导致每页只有第一个日期输入被增强
    $$('input[type="date"], input[type="month"]').forEach(initDatePicker);
  }

  function initDatePicker(input) {
    if (input.dataset.hlDate) return;
    input.dataset.hlDate = '1';
    const wrap = document.createElement('span');
    wrap.className = 'hl-date';
    input.parentNode.insertBefore(wrap, input);
    wrap.appendChild(input);
    input.classList.add('hidden');

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'hl-date-trigger';
    if (input.hasAttribute('aria-label')) btn.setAttribute('aria-label', input.getAttribute('aria-label'));
    btn.setAttribute('aria-haspopup', 'dialog');
    btn.setAttribute('aria-expanded', 'false');
    btn.innerHTML = '<svg class="icon sm"><use href="#i-calendar-days"></use></svg><span class="hl-date-label"></span>';
    wrap.appendChild(btn);
    const labelEl = $('.hl-date-label', btn);

    let menu = null;
    let vy = 0, vm = 0; // 面板正在浏览的年/月
    // 视图状态：days=日格子（默认）；months=月格子（月输入框为终选 / 日输入框为中转）；years=年份直达
    let view = 'days';
    let yBase = 0;      // 年份视图当前页的起始年
    let origin = 'days'; // 从哪个视图进入年份直达，选完回到哪

    const fmt = (d) => d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
    const parse = (s) => (/^\d{4}-\d{2}-\d{2}$/.test(s || '') ? new Date(s + 'T00:00:00') : null);
    const today = () => { const d = new Date(); return new Date(d.getFullYear(), d.getMonth(), d.getDate()); };

    function renderLabel() {
      labelEl.textContent = input.type === 'month' && input.closest('.month-jump') && input.value
        ? input.value.replace('-', ' 年 ') + ' 月' : input.value || '选择日期';
      labelEl.classList.toggle('ph', !input.value);
    }

    function ensureMenu() {
      if (menu) return menu;
      menu = document.createElement('div');
      menu.className = 'hl-date-menu';
      menu.setAttribute('role', 'dialog');
      menu.setAttribute('aria-label', input.type === 'month' ? '选择月份' : '选择日期');
      // 面板内点击：选日期 / 翻月 / 今天 / 清除（menu 懒创建，监听必须在这里挂）
      menu.addEventListener('click', (e) => {
        const goyears = e.target.closest('[data-goyears]');
        if (goyears) { yBase = Math.floor(vy / 12) * 12; origin = view; view = 'years'; return setTimeout(renderPanel, 0); }
        const gomons = e.target.closest('[data-gomons]');
        if (gomons) { view = 'months'; return setTimeout(renderPanel, 0); }
        const year = e.target.closest('[data-year]');
        if (year) { vy = Number(year.dataset.year); view = origin; return setTimeout(renderPanel, 0); }
        const ypage = e.target.closest('[data-ypage]');
        if (ypage) { yBase += Number(ypage.dataset.ypage); return setTimeout(renderPanel, 0); }
        const setmon = e.target.closest('[data-setmon]');
        if (setmon) { vm = Number(setmon.dataset.setmon); view = 'days'; return setTimeout(renderPanel, 0); }
        const mon = e.target.closest('[data-mon]');
        if (mon) return pick(mon.dataset.mon);
        const yr = e.target.closest('[data-yr]');
        if (yr) {
          vy += Number(yr.dataset.yr);
          // 重绘会替换 innerHTML、摘除正冒泡中的按钮节点，document 委托关层会把已脱离
          // DOM 的点击目标误判为外部点击而关掉弹层；推迟到冒泡结束后再重绘
          return setTimeout(renderPanel, 0);
        }
        const thisMon = e.target.closest('[data-thismonth]');
        if (thisMon) {
          const d = today(); vy = d.getFullYear(); vm = d.getMonth() + 1;
          renderPanel();
          return pick(vy + '-' + pad2(vm));
        }
        const day = e.target.closest('[data-day]');
        if (day) return pick(day.dataset.day);
        const nav = e.target.closest('[data-nav]');
        if (nav) {
          vm += Number(nav.dataset.nav);
          if (vm > 12) { vm = 1; vy++; }
          if (vm < 1) { vm = 12; vy--; }
          // 同 data-yr：推迟重绘，避免冒泡中的按钮节点被摘除后误触发外部关层
          return setTimeout(renderPanel, 0);
        }
        if (e.target.closest('[data-today]')) {
          const d = today(); vy = d.getFullYear(); vm = d.getMonth() + 1;
          renderPanel();
          return pick(fmt(d));
        }
        if (e.target.closest('[data-clear]')) {
          input.value = '';
          input.dispatchEvent(new Event('change', { bubbles: true }));
          renderLabel();
          toggle(false);
          btn.focus();
        }
      });
      wrap.appendChild(menu);
      return menu;
    }

    function renderPanel() {
      if (picker?.wrap === wrap) schedulePlace();
      const isMonth = input.type === 'month';
      const sel = input.value;
      const nowD = new Date();
      const curYear = nowD.getFullYear();
      const curMon = nowD.getMonth() + 1;

      /* 年份直达视图：12 格翻页，点某年回到来源视图 */
      if (view === 'years') {
        let cells = '';
        for (let y = yBase; y < yBase + 12; y++) {
          const cls = 'hl-date-cell hl-date-yr' + (String(y) === String(sel).slice(0, 4) ? ' selected' : '') + (y === curYear ? ' today' : '');
          cells += '<button type="button" class="' + cls + '" data-year="' + y + '">' + y + '</button>';
        }
        menu.innerHTML =
          '<div class="hl-date-head">' +
            '<button type="button" class="hl-date-nav" data-ypage="-12" aria-label="前 12 年"><svg class="icon sm"><use href="#i-chevron-left"></use></svg></button>' +
            '<div class="hl-date-title"><span>' + yBase + ' - ' + (yBase + 11) + '</span></div>' +
            '<button type="button" class="hl-date-nav" data-ypage="12" aria-label="后 12 年"><svg class="icon sm"><use href="#i-chevron-right"></use></svg></button>' +
          '</div>' +
          '<div class="hl-date-grid hl-date-yr-grid">' + cells + '</div>';
        return;
      }

      /* 月份视图：月输入框是终选（data-mon 落值）；日输入框是直达中转（data-setmon 只切月） */
      if (view === 'months') {
        const curYM = curYear + '-' + pad2(curMon);
        const final = isMonth;
        let cells = '';
        for (let m = 1; m <= 12; m++) {
          const ms = vy + '-' + pad2(m);
          const active = final ? ms === sel : m === vm;
          const cls = 'hl-date-cell hl-date-mon' + (active ? ' selected' : '') + (ms === curYM ? ' today' : '');
          cells += '<button type="button" class="' + cls + '" data-' + (final ? 'mon' : 'setmon') + '="' + (final ? ms : m) + '">' + m + ' 月</button>';
        }
        menu.innerHTML =
          '<div class="hl-date-head">' +
            '<button type="button" class="hl-date-nav" data-yr="-1" aria-label="上一年"><svg class="icon sm"><use href="#i-chevron-left"></use></svg></button>' +
            '<div class="hl-date-title"><button type="button" class="hl-date-tb" data-goyears>' + vy + ' 年</button></div>' +
            '<button type="button" class="hl-date-nav" data-yr="1" aria-label="下一年"><svg class="icon sm"><use href="#i-chevron-right"></use></svg></button>' +
          '</div>' +
          '<div class="hl-date-grid hl-date-mon-grid">' + cells + '</div>' +
          (final
            ? '<div class="hl-date-foot">' +
                '<button type="button" class="hl-date-act" data-clear>清除</button>' +
                '<span class="spacer"></span>' +
                '<button type="button" class="hl-date-act" data-thismonth>本月</button>' +
              '</div>'
            : '');
        return;
      }

      /* 日期视图：标题的年/月都可点直达 */
      const tStr = fmt(today());
      const offset = (new Date(vy, vm - 1, 1).getDay() + 6) % 7;
      const days = new Date(vy, vm, 0).getDate();
      let cells = '';
      for (let i = 0; i < offset; i++) cells += '<span class="hl-date-cell blank"></span>';
      for (let d = 1; d <= days; d++) {
        const ds = vy + '-' + pad2(vm) + '-' + pad2(d);
        const cls = 'hl-date-cell' + (ds === sel ? ' selected' : '') + (ds === tStr ? ' today' : '');
        cells += '<button type="button" class="' + cls + '" data-day="' + ds + '">' + d + '</button>';
      }
      menu.innerHTML =
        '<div class="hl-date-head">' +
          '<button type="button" class="hl-date-nav" data-nav="-1" aria-label="上个月"><svg class="icon sm"><use href="#i-chevron-left"></use></svg></button>' +
          '<div class="hl-date-title">' +
            '<button type="button" class="hl-date-tb" data-goyears>' + vy + ' 年</button>' +
            '<button type="button" class="hl-date-tb" data-gomons>' + vm + ' 月</button>' +
          '</div>' +
          '<button type="button" class="hl-date-nav" data-nav="1" aria-label="下个月"><svg class="icon sm"><use href="#i-chevron-right"></use></svg></button>' +
        '</div>' +
        '<div class="hl-date-week">' + DATE_DOW.map((d) => '<span>' + d + '</span>').join('') + '</div>' +
        '<div class="hl-date-grid">' + cells + '</div>' +
        '<div class="hl-date-foot">' +
          '<button type="button" class="hl-date-act" data-clear>清除</button>' +
          '<span class="spacer"></span>' +
          '<button type="button" class="hl-date-act" data-today>今天</button>' +
        '</div>';
    }

    function toggle(force) {
      const wantOpen = force ?? (picker?.wrap !== wrap);
      if (!wantOpen) return closePicker();
      view = input.type === 'month' ? 'months' : 'days';
      const mv = String(input.value || '');
      if (input.type === 'month' && /^\d{4}-\d{2}$/.test(mv)) {
        vy = Number(mv.slice(0, 4)); vm = Number(mv.slice(5, 7));
      } else {
        const base = parse(input.value) || today();
        vy = base.getFullYear(); vm = base.getMonth() + 1;
      }
      ensureMenu();
      renderPanel();
      openPicker(wrap, menu, btn);
    }

    function pick(dateStr) {
      input.value = dateStr;
      input.dispatchEvent(new Event('change', { bubbles: true }));
      renderLabel();
      toggle(false);
      btn.focus();
    }

    btn.addEventListener('click', () => toggle());
    renderLabel();
  }

  /* ============================ 侧栏滚动记忆 ============================ */
  function initSwitchers() {
    const balances = $('.balances');
    if (balances) {
      balances.addEventListener('keydown', e => {
        if (e.key === 'Escape' && balances.open) {
          balances.open = false;
          $('summary', balances).focus();
        }
      });
    }
    $$('[data-switcher]').forEach(container => {
      const buttons = $$('.view-tabs button[aria-controls]', container);
      const report = container.classList.contains('report-views');
      function activate(button) {
        buttons.forEach(other => {
          const active = other === button;
          other.setAttribute('aria-pressed', String(active));
          document.getElementById(other.getAttribute('aria-controls')).hidden = !active;
        });
        if (report) {
          const hash = '#' + button.getAttribute('aria-controls');
          $$('.report-dates form').forEach(form => { form.action = '/reports' + hash; });
          $$('.report-presets a').forEach(link => { link.hash = hash; });
        }
      }
      buttons.forEach(button => button.addEventListener('click', e => {
        const switching = button.getAttribute('aria-pressed') !== 'true';
        activate(button);
        if (switching && e.detail && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
          const panel = document.getElementById(button.getAttribute('aria-controls'));
          panel.animate?.([{ opacity: .7, transform: 'translateY(3px)' }, { opacity: 1, transform: 'none' }],
            { duration: 150, easing: 'ease-out' });
        }
        if (report) history.replaceState(null, '', '#' + button.getAttribute('aria-controls'));
      }));
      if (report) {
        const requested = location.hash.slice(1) || (new URLSearchParams(location.search).has('top') ? 'byCategory' : '');
        activate(buttons.find(b => b.getAttribute('aria-controls') === requested) || buttons[0]);
      }
    });
  }

  function initSidebar() {
    const menu = $('#sidebarNav');
    if (!menu) return;
    const input = $('#jumpText');
    const links = $$('.nav-item', menu);
    const aliases = { ai: 'ai 拍照 截图 识别', transactions: '流水 明细 交易', home: '首页 概览', reports: '统计 图表', about: '版本 日志 更新', import: '微信 支付宝', export: '备份 恢复' };
    function filter() {
      const q = input.value.trim().toLowerCase();
      let count = 0;
      links.forEach(link => {
        link.hidden = !(link.textContent + ' ' + (aliases[link.dataset.key] || '')).toLowerCase().includes(q);
        if (!link.hidden) count++;
      });
      $$('.nav-group', menu).forEach(group => { group.hidden = !$('.nav-item:not([hidden])', group); });
      $('#jumpBills').hidden = !q;
      $('.jump-empty', menu).hidden = count > 0;
      menu.classList.toggle('searching', !!q);
    }
    function open(e) {
      input.value = '';
      filter();
      const browsing = e.currentTarget.id === 'navBurger' && matchMedia('(pointer: coarse)').matches;
      input.autofocus = !browsing;
      menu.showModal();
      menu.scrollTop = 0;
      document.body.classList.add('nav-open');
      if (browsing) $('#navDrawerClose').focus(); else input.focus();
    }
    $$('#navBurger, [data-jump]').forEach(btn => btn.addEventListener('click', open));
    input.addEventListener('input', filter);
    input.addEventListener('keydown', e => {
      if (e.key !== 'Enter' || e.isComposing) return;
      const first = links.find(link => !link.hidden);
      if (first || !input.value.trim()) {
        e.preventDefault();
        first?.click();
      }
    });
    menu.addEventListener('keydown', e => {
      if (e.isComposing) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        menu.close();
        return;
      }
      if (!['ArrowDown','ArrowUp'].includes(e.key)) return;
      const choices = [input, ...links.filter(link => !link.hidden)];
      const i = choices.indexOf(document.activeElement);
      if (i < 0) return;
      e.preventDefault();
      choices[(i + (e.key === 'ArrowUp' ? -1 : 1) + choices.length) % choices.length].focus();
    });
    document.addEventListener('keydown', e => {
      if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'k' || e.isComposing || e.altKey || e.repeat) return;
      if ($('dialog[open]') && !menu.open) return;
      e.preventDefault();
      closePicker();
      if (menu.open) menu.close(); else open(e);
    });
    $('#navDrawerClose').addEventListener('click', () => menu.close());
    menu.addEventListener('close', () => document.body.classList.remove('nav-open'));
    menu.addEventListener('click', (e) => {
      if (e.target !== menu) return;
      const box = menu.getBoundingClientRect();
      if (e.clientX < box.left || e.clientX > box.right || e.clientY < box.top || e.clientY > box.bottom) menu.close();
    });
  }

  function initUserMenu() {
    const btn = $('#userMenuBtn');
    const drop = $('#userMenuDrop');
    if (!btn || !drop) return;
    const setOpen = (open) => {
      drop.classList.toggle('hidden', !open);
      btn.setAttribute('aria-expanded', String(open));
    };
    btn.addEventListener('click', () => setOpen(drop.classList.contains('hidden')));
    const outside = e => {
      if (!drop.classList.contains('hidden') && !btn.contains(e.target) && !drop.contains(e.target)) setOpen(false);
    };
    document.addEventListener('click', outside);
    document.addEventListener('focusin', outside);
    $('#userMenu').addEventListener('keydown', e => {
      if (e.key === 'Escape' && !drop.classList.contains('hidden')) {
        setOpen(false);
        btn.focus();
      }
    });
  }

  // 立即显示新主题，串行保存最终选择，避免刷新页面丢失未提交的记账内容。
  function initTheme() {
    const link = $('.theme-link');
    if (!link) return;
    const root = document.documentElement;
    let saved = root.dataset.theme;
    let saving = false;
    function display(mode) {
      const dark = mode === 'dark';
      root.dataset.theme = mode;
      link.href = dark ? '/theme/light' : '/theme/dark';
      link.setAttribute('aria-checked', String(dark));
      $('meta[name="theme-color"]').content = dark ? '#1c1e26' : '#f8f6f0';
    }
    async function save() {
      if (saving) return;
      saving = true;
      try {
        while (saved !== root.dataset.theme) {
          const mode = root.dataset.theme;
          const res = await fetch('/theme/' + mode, { headers: { Accept: 'application/json' }, cache: 'no-store', keepalive: true });
          if (!res.ok || (await res.json()).theme !== mode) throw Error();
          saved = mode;
        }
      } catch {
        display(saved);
        toast('主题未能保存，请稍后重试', 'error');
      } finally { saving = false; }
    }
    link.addEventListener('click', e => {
      if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
      e.preventDefault();
      display(root.dataset.theme === 'dark' ? 'light' : 'dark');
      save();
    });
    link.addEventListener('keydown', e => {
      if (e.key === ' ') { e.preventDefault(); if (!e.repeat) link.click(); }
    });
  }

  /* ============================ 头像上传 ============================ */
  /** 通用头像选择绑定：pickEl 点击弹文件框，fileEl 选中后上传。任何页面都可调用 */
  function bindAvatarPicker(pickEl, fileEl) {
    if (!pickEl || !fileEl) return;
    pickEl.addEventListener('click', (e) => {
      e.stopPropagation(); // 头像在用户菜单按钮内：只开文件框，不展开下拉
      fileEl.click();
    });
    fileEl.addEventListener('change', async () => {
      const f = fileEl.files[0];
      fileEl.value = '';
      if (!f) return;
      if (!/^image\//.test(f.type)) return toast('请选择图片文件', 'warn');
      if (f.size > 2 * 1024 * 1024) return toast('头像请小于 2MB', 'warn');
      try {
        const dataUrl = await fileToDataUrl(f);
        const res = await postJson('/settings/avatar', { dataUrl });
        if (!res.ok) return toast(res.error || '上传失败', 'error');
        toast('头像已更新', 'success');
        setTimeout(() => window.location.reload(), 600);
      } catch (e) {
        toast('上传失败：' + e.message, 'error');
      }
    });
  }

  function initAvatarUpload() {
    // 设置页的「换头像」按钮
    bindAvatarPicker($('#avatarPick'), $('#avatarFile'));
    // 顶栏头像只负责打开个人菜单，在菜单中明确选择更换。
    bindAvatarPicker($('#userMenuAvatar'), $('#userAvatarFile'));
    const clearBtn = $('#avatarClear');
    if (clearBtn) {
      clearBtn.addEventListener('click', async () => {
        if (!confirm('恢复为默认头像（首字母色块）？')) return;
        const res = await postJson('/settings/avatar/clear', {});
        if (!res.ok) return toast(res.error || '操作失败', 'error');
        toast('已恢复默认头像', 'success');
        setTimeout(() => window.location.reload(), 600);
      });
    }
  }

  document.addEventListener('DOMContentLoaded', () => {
    initTheme();
    initSidebar();
    initSwitchers();
    initUserMenu();
    initAvatarUpload();
    initTxnForm();
    initAiPage();
    initImportPage();
    initSettings();
    initBulk();
    initConfirm();
    initLightbox();
    initChartTips();
    initListActions();
    initTxnDetail();
    initNumberInputs();
    // 原控件仍负责校验，出错时将焦点交给可见触发器。
    document.addEventListener('invalid', event => {
      const el = event.target;
      if (!el.matches('.hl-date input, .hl-select select')) return;
      const trigger = $('button', el.parentElement);
      if (!trigger) return;
      event.preventDefault();
      const fold = el.closest('details');
      if (fold) fold.open = true;
      if (!trigger.hasAttribute('aria-invalid')) {
        const warning = document.createElement('span');
        warning.className = 'field-warning';
        warning.setAttribute('role', 'alert');
        warning.textContent = el.closest('.hl-date') ? '请选择日期' : '请完成必填选项';
        trigger.setAttribute('aria-invalid', 'true');
        trigger.after(warning);
        el.addEventListener('change', () => {
          trigger.removeAttribute('aria-invalid');
          warning.remove();
        }, { once: true });
      }
      trigger.focus();
    }, true);
    initDatePickers();
    initCurrencySymbol();
    enhanceSelects();
  });
})();
