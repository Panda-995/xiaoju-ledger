'use strict';
(() => {
  const root = document.documentElement;
  const toggle = document.getElementById('railToggle');
  const nav = document.querySelector('#primaryRail nav');
  if (nav && toggle) {
    let end;
    function syncLabel() {
      const narrow = root.dataset.rail === 'small';
      toggle.setAttribute('aria-expanded', String(!narrow));
      toggle.title = narrow ? '展开侧栏' : '收起侧栏';
      toggle.setAttribute('aria-label', toggle.title);
    }
    syncLabel();
    toggle.addEventListener('click', e => {
      clearTimeout(end);
      root.classList.toggle('rail-moving', !!e.detail);
      root.dataset.rail = root.dataset.rail === 'small' ? 'wide' : 'small';
      syncLabel();
      try { localStorage.setItem('hl.rail', root.dataset.rail); } catch {}
      end = setTimeout(() => root.classList.remove('rail-moving'), 260);
    });
    const selected = nav.querySelector('[aria-current]');
    if (selected && selected.offsetTop + selected.offsetHeight > nav.clientHeight) nav.scrollTop = selected.offsetTop - 40;
    // 单个背景随指针移动，避免多行同时亮起。
    const cursor = document.createElement('i');
    cursor.className = 'rail-cursor';
    nav.prepend(cursor);
    nav.addEventListener('pointerover', event => {
      const link = event.target.closest('.rail-link');
      if (!link || event.pointerType !== 'mouse') return;
      cursor.style.height = link.offsetHeight + 'px';
      cursor.style.transform = 'translateY(' + link.offsetTop + 'px)';
      cursor.style.opacity = link.hasAttribute('aria-current') ? 0 : 1;
    });
    nav.addEventListener('pointerleave', () => { cursor.style.opacity = 0; });
  }

  const balances = document.querySelector('.balances');
  if (balances) balances.addEventListener('click', () => {
    const list = document.getElementById('balanceList');
    list.hidden = !list.hidden;
    balances.setAttribute('aria-expanded', String(!list.hidden));
  });

  const bars = document.querySelector('.day-bars');
  if (bars) {
    const label = document.querySelector('.pulse-label');
    const normal = label.textContent;
    const links = Array.from(bars.children);
    const detail = document.querySelector('.pulse-detail');
    let finger, picked, suppressTap = false;
    function preview(link) {
      const active = picked || link;
      label.textContent = active ? active.dataset.day : normal;
      bars.parentElement.classList.toggle('is-reading', !!active);
    }
    // 小屏每天只有约 10px。水平滑动可精确选日，纵向滚动仍由浏览器处理。
    function pick(link) {
      picked?.classList.remove('reading');
      picked = link;
      detail.hidden = !picked;
      if (picked) {
        picked.classList.add('reading');
        detail.href = picked.href;
      }
      preview();
    }
    bars.addEventListener('pointerdown', e => {
      suppressTap = false;
      pick(null);
      if (e.pointerType !== 'mouse' && e.isPrimary) finger = { id: e.pointerId, start: e.clientX };
    });
    bars.addEventListener('pointermove', e => {
      if (e.pointerId !== finger?.id || (!picked && Math.abs(e.clientX - finger.start) < 6)) return;
      suppressTap = true;
      const rect = bars.getBoundingClientRect();
      const n = Math.floor((e.clientX - rect.left) / rect.width * links.length);
      const link = links[Math.max(0, Math.min(links.length - 1, n))];
      if (link !== picked) pick(link);
    });
    bars.addEventListener('pointerup', () => { finger = null; });
    bars.addEventListener('pointercancel', () => { finger = null; pick(null); });
    bars.addEventListener('click', e => {
      if (suppressTap && e.detail) e.preventDefault();
      suppressTap = false;
    });
    links.forEach((link, index) => {
      link.tabIndex = index === 0 ? 0 : -1;
      link.querySelector('i').style.animationDelay = index * 7 + 'ms';
      link.addEventListener('pointerenter', e => {
        if (e.pointerType === 'mouse') { if (picked) pick(null); preview(link); }
      });
      link.addEventListener('focus', () => {
        links.forEach(other => { other.tabIndex = other === link ? 0 : -1; });
        preview(link);
      });
    });
    bars.addEventListener('keydown', e => {
      if (!['ArrowLeft','ArrowRight','Home','End'].includes(e.key)) return;
      e.preventDefault();
      pick(null);
      const i = links.indexOf(e.target);
      const dest = e.key === 'Home' ? 0 : e.key === 'End' ? links.length - 1 : i + (e.key === 'ArrowRight' ? 1 : -1);
      links[dest]?.focus();
    });
    bars.addEventListener('pointerleave', () => preview(bars.contains(document.activeElement) ? document.activeElement : null));
    bars.addEventListener('focusout', () => preview(null));
  }

  const filter = document.getElementById('releaseFilter');
  if (filter) {
    const rows = Array.from(document.querySelectorAll('.release-log details'));
    filter.addEventListener('input', () => {
      const query = filter.value.trim().toLowerCase();
      for (const row of rows) {
        row.hidden = !row.textContent.toLowerCase().includes(query);
        row.open = query ? !row.hidden : row === rows[0];
      }
      document.getElementById('releaseEmpty').hidden = rows.some(row => !row.hidden);
    });
  }
})();
