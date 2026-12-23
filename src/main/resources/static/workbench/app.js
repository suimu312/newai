'use strict';

/* ==========================================================================
   NewAI Workbench — 本地优先的今日工作台
   ========================================================================== */

const STORAGE_KEY = 'newai.workbench.tasks.v1';
const AI_CONFIG_KEY = 'newai.workbench.ai.v1';
const STATUSES = ['todo', 'doing', 'done'];
const STATUS_LABEL = { todo: '待办', doing: '进行中', done: '已完成' };
const PRIORITY_LABEL = { low: '低优先', medium: '中优先', high: '高优先' };
const SEGMENT_COUNT = 24;
const REDUCED_MOTION = window.matchMedia('(prefers-reduced-motion: reduce)');

const ICON = {
  check: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.5l4.3 4.3L19 7"/></svg>',
  grip: '<svg width="15" height="15" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><circle cx="9" cy="6" r="1.5"/><circle cx="15" cy="6" r="1.5"/><circle cx="9" cy="12" r="1.5"/><circle cx="15" cy="12" r="1.5"/><circle cx="9" cy="18" r="1.5"/><circle cx="15" cy="18" r="1.5"/></svg>',
  pencil: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 20l4.2-1 10.6-10.6a2.1 2.1 0 0 0 0-3l-.2-.2a2.1 2.1 0 0 0-3 0L5 15.8 4 20Z"/><path d="M13.5 6.5l4 4"/></svg>',
  trash: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h16M9 7V5h6v2M7 7l.8 12h8.4L17 7M10 11v5M14 11v5"/></svg>',
  spark: '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M12 2.8c.55 4.72 2.93 7.1 7.65 7.65-4.72.55-7.1 2.93-7.65 7.65-.55-4.72-2.93-7.1-7.65-7.65 4.72-.55 7.1-2.93 7.65-7.65Z" fill="currentColor"/></svg>',
  copy: '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="8" y="8" width="11" height="12" rx="2.5"/><path d="M16 8V6.5A2.5 2.5 0 0 0 13.5 4h-6A2.5 2.5 0 0 0 5 6.5v8A2.5 2.5 0 0 0 7.5 17H8"/></svg>',
  send: '<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 19V5M6 11l6-6 6 6"/></svg>',
  stop: '<svg width="12" height="12" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="5" y="5" width="14" height="14" rx="3"/></svg>',
  plus: '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>'
};

const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));


function cssEscape(value) {
  if (window.CSS && typeof window.CSS.escape === 'function') return window.CSS.escape(value);
  return String(value).replace(/["\\]/g, '\\$&');
}

function uid() {
  if (window.crypto && typeof window.crypto.randomUUID === 'function') return window.crypto.randomUUID();
  return 't-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 9);
}


function truncate(text, max) {
  const str = String(text || '');
  return str.length > max ? str.slice(0, max - 1) + '…' : str;
}

function normalizeBase(value) {
  const raw = String(value || '').trim();
  if (!raw) return '';
  try {
    const url = new URL(raw);
    if (url.protocol !== 'http:' && url.protocol !== 'https:') return '';
    return url.origin + url.pathname.replace(/\/+$/, '');
  } catch (error) {
    return '';
  }
}

/* ---------- 日期 ---------- */

function updateDates() {
  const now = new Date();
  const monthDay = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' }).format(now);
  const weekday = new Intl.DateTimeFormat('zh-CN', { weekday: 'long' }).format(now);
  const year = now.getFullYear();
  const topDate = $('#topDate');
  const heroDate = $('#heroDate');
  const footerYear = $('#footerYear');
  if (topDate) topDate.textContent = `${monthDay} · ${weekday}`;
  if (heroDate) heroDate.textContent = `${monthDay} ${weekday}`;
  if (footerYear) footerYear.textContent = `© ${year}`;
}

/* ---------- 示例任务与持久化 ---------- */

function buildSeedTasks() {
  const now = Date.now();
  const seed = [
    {
      title: '为 NewAI 补充 RAG 评测用例',
      note: '覆盖路由、护栏与回答命中率三个维度',
      status: 'todo', priority: 'high', tag: 'NewAI'
    },
    {
      title: '整理本周阅读笔记',
      note: '把零散摘录归档成一篇短文',
      status: 'todo', priority: 'medium', tag: '成长'
    },
    {
      title: '把 NewAI 助手接入工作台',
      note: '通过 /ai/chat 的 SSE 流式接口，实时拆解今日任务',
      status: 'doing', priority: 'high', tag: 'NewAI'
    },
    {
      title: '打磨工作台动效细节',
      note: '拖拽、状态切换与进度条过渡',
      status: 'doing', priority: 'medium', tag: '设计'
    },
    {
      title: '梳理 NewAI 项目结构',
      note: '确认 SSE、RAG、Tool Calling 三条链路',
      status: 'done', priority: 'medium', tag: 'NewAI'
    },
    {
      title: '晨间规划与优先级排序',
      note: '确定今天最重要的三件事',
      status: 'done', priority: 'medium', tag: '日常'
    },
    {
      title: '回复合作方邮件',
      note: '同步下周演示的时间安排',
      status: 'done', priority: 'high', tag: '沟通'
    },
    {
      title: '30 分钟午间散步',
      note: '离开屏幕，给大脑留点空白',
      status: 'done', priority: 'low', tag: '生活'
    }
  ];
  return seed.map((item, index) => ({
    id: 'seed-' + (index + 1),
    title: item.title,
    note: item.note,
    status: item.status,
    priority: item.priority,
    tag: item.tag,
    createdAt: now - (seed.length - index) * 60000,
    completedAt: item.status === 'done' ? now - index * 60000 : null
  }));
}

function sanitizeTask(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const title = typeof raw.title === 'string' ? raw.title.trim().slice(0, 60) : '';
  if (!title) return null;
  const status = STATUSES.includes(raw.status) ? raw.status : 'todo';
  const priority = ['low', 'medium', 'high'].includes(raw.priority) ? raw.priority : 'medium';
  return {
    id: typeof raw.id === 'string' && raw.id ? raw.id : uid(),
    title,
    note: typeof raw.note === 'string' ? raw.note.trim().slice(0, 180) : '',
    status,
    priority,
    tag: typeof raw.tag === 'string' ? raw.tag.trim().replace(/^#/, '').slice(0, 14) : '',
    createdAt: Number.isFinite(raw.createdAt) ? raw.createdAt : Date.now(),
    completedAt: status === 'done' ? (Number.isFinite(raw.completedAt) ? raw.completedAt : Date.now()) : null
  };
}

function loadTasks() {
  const raw = safeStorageGet(STORAGE_KEY);
  if (raw === null) {
    const seeded = buildSeedTasks();
    saveTasksToStorage(seeded);
    return seeded;
  }
  try {
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) throw new Error('invalid tasks');
    const cleaned = parsed.map(sanitizeTask).filter(Boolean);
    const seen = new Set();
    return cleaned.filter((task) => {
      if (seen.has(task.id)) return false;
      seen.add(task.id);
      return true;
    });
  } catch (error) {
    const seeded = buildSeedTasks();
    saveTasksToStorage(seeded);
    return seeded;
  }
}

function saveTasksToStorage(list) {
  return safeStorageSet(STORAGE_KEY, JSON.stringify(list));
}

let tasks = loadTasks();

function getTasksByStatus(status) {
  return tasks.filter((task) => task.status === status);
}

function findTask(id) {
  return tasks.find((task) => task.id === id) || null;
}

function saveTasks() {
  if (!saveTasksToStorage(tasks)) {
    showToast('浏览器存储不可用，当前修改仅在本次会话有效');
  }
  scheduleServerSync();
}

/* ---------- 页面元素引用 ---------- */

const els = {
  board: $('#board'),
  boardViewport: $('#boardViewport'),
  percentNumber: $('#percentNumber'),
  heroCaption: $('#heroCaption'),
  segments: $('#segments'),
  statDone: $('#statDone'),
  statDoing: $('#statDoing'),
  statTodo: $('#statTodo'),
  statTotal: $('#statTotal'),
  heroBadge: $('#heroBadge'),
  heroBadgeText: $('#heroBadgeText'),
  focusTitle: $('#focusTitle'),
  focusJump: $('#focusJump'),
  tagSuggestions: $('#tagSuggestions'),
  liveRegion: $('#liveRegion'),
  toast: $('#toast'),
  toastMsg: $('#toastMsg'),
  toastAction: $('#toastAction'),
  taskModal: $('#taskModal'),
  taskForm: $('#taskForm'),
  titleField: $('#titleField'),
  titleError: $('#titleError'),
  taskTitleInput: $('#taskTitleInput'),
  taskNoteInput: $('#taskNoteInput'),
  taskTagInput: $('#taskTagInput'),
  modalEyebrow: $('#modalEyebrow'),
  modalTitle: $('#modalTitle'),
  modalSubmitText: $('#modalSubmitText'),
  modalCloseBtn: $('#modalCloseBtn'),
  modalCancelBtn: $('#modalCancelBtn'),
  openAiBtn: $('#openAiBtn'),
  openAiTileBtn: $('#openAiTileBtn'),
  newTaskBtn: $('#newTaskBtn'),
  authBtn: $('#authBtn'),
  authBtnLabel: $('#authBtnLabel'),
  authDot: $('#authDot'),
  footerSync: $('#footerSync'),
  authModal: $('#authModal'),
  authModalTitle: $('#authModalTitle'),
  authForm: $('#authForm'),
  authTabs: $('#authTabs'),
  authTabLogin: $('#authTabLogin'),
  authTabRegister: $('#authTabRegister'),
  authUsernameInput: $('#authUsernameInput'),
  authDisplayNameInput: $('#authDisplayNameInput'),
  authDisplayNameField: $('#authDisplayNameField'),
  authPasswordInput: $('#authPasswordInput'),
  authError: $('#authError'),
  authSubmitBtn: $('#authSubmitBtn'),
  authSubmitText: $('#authSubmitText'),
  authCloseBtn: $('#authCloseBtn'),
  authCancelBtn: $('#authCancelBtn'),
  authAccountBox: $('#authAccountBox'),
  authAccountName: $('#authAccountName'),
  authAccountMeta: $('#authAccountMeta'),
  authAccountActions: $('#authAccountActions'),
  authLogoutBtn: $('#authLogoutBtn'),
  settingsHint: $('#settingsHint'),
  aiDrawer: $('#aiDrawer'),
  drawerBackdrop: $('#drawerBackdrop'),
  aiCloseBtn: $('#aiCloseBtn'),
  aiSettingsBtn: $('#aiSettingsBtn'),
  aiSettings: $('#aiSettings'),
  apiBaseInput: $('#apiBaseInput'),
  memoryIdInput: $('#memoryIdInput'),
  aiSettingsApply: $('#aiSettingsApply'),
  aiSettingsReset: $('#aiSettingsReset'),
  aiMessages: $('#aiMessages'),
  aiWelcome: $('#aiWelcome'),
  quickPrompts: $('#quickPrompts'),
  conversationSelect: $('#conversationSelect'),
  newConversationBtn: $('#newConversationBtn'),
  deleteConversationBtn: $('#deleteConversationBtn'),
  aiInput: $('#aiInput'),
  aiSendBtn: $('#aiSendBtn'),
  aiStatusDot: $('#aiStatusDot'),
  drawerStatusDot: $('#drawerStatusDot'),
  drawerStatusText: $('#drawerStatusText'),
  endpointHint: $('#endpointHint')
};

/* ---------- 渲染：分段进度条与概览 ---------- */

function buildSegments() {
  if (!els.segments) return;
  const frag = document.createDocumentFragment();
  for (let i = 0; i < SEGMENT_COUNT; i += 1) {
    const seg = document.createElement('span');
    seg.className = 'segment';
    seg.style.setProperty('--i', String(i));
    frag.appendChild(seg);
  }
  els.segments.innerHTML = '';
  els.segments.appendChild(frag);
}

function computeStats() {
  const done = getTasksByStatus('done').length;
  const doing = getTasksByStatus('doing').length;
  const todo = getTasksByStatus('todo').length;
  const total = done + doing + todo;
  const percent = total ? Math.round((done / total) * 100) : 0;
  return { done, doing, todo, total, percent };
}

let displayedPercent = 0;
let percentRaf = 0;
let percentFallbackTimer = 0;

function animatePercent(target) {
  cancelAnimationFrame(percentRaf);
  window.clearTimeout(percentFallbackTimer);
  if (REDUCED_MOTION.matches) {
    displayedPercent = target;
    els.percentNumber.textContent = String(target);
    return;
  }
  const from = displayedPercent;
  const delta = target - from;
  if (delta === 0) {
    displayedPercent = target;
    els.percentNumber.textContent = String(target);
    return;
  }
  const duration = 560;
  const startedAt = performance.now();
  const finish = () => {
    displayedPercent = target;
    els.percentNumber.textContent = String(target);
  };
  const tick = (now) => {
    const progress = Math.min(1, (now - startedAt) / duration);
    if (progress >= 1) {
      finish();
      return;
    }
    const eased = 1 - Math.pow(1 - progress, 3);
    const value = Math.round(from + delta * eased);
    displayedPercent = value;
    els.percentNumber.textContent = String(value);
    percentRaf = requestAnimationFrame(tick);
  };
  percentRaf = requestAnimationFrame(tick);
  // 页面切到后台或 rAF 被节流时，保证数字最终仍落到正确值
  percentFallbackTimer = window.setTimeout(finish, duration + 100);
}

function updateHero(options = {}) {
  const stats = computeStats();
  const { done, doing, todo, total, percent } = stats;

  if (options.instant) {
    cancelAnimationFrame(percentRaf);
    window.clearTimeout(percentFallbackTimer);
    displayedPercent = percent;
    els.percentNumber.textContent = String(percent);
  } else {
    animatePercent(percent);
  }

  els.statDone.textContent = String(done);
  els.statDoing.textContent = String(doing);
  els.statTodo.textContent = String(todo);
  els.statTotal.textContent = String(total);

  const segs = $$('.segment', els.segments);
  const doneSeg = total ? Math.round((done / total) * SEGMENT_COUNT) : 0;
  let doingSeg = total ? Math.round((doing / total) * SEGMENT_COUNT) : 0;
  if (doneSeg + doingSeg > SEGMENT_COUNT) doingSeg = Math.max(0, SEGMENT_COUNT - doneSeg);
  segs.forEach((seg, index) => {
    seg.classList.toggle('is-done', index < doneSeg);
    seg.classList.toggle('is-doing', index >= doneSeg && index < doneSeg + doingSeg);
  });
  els.segments.setAttribute('aria-label', `今日完成度 ${percent}%，已完成 ${done} 项，进行中 ${doing} 项，待办 ${todo} 项`);

  let caption;
  if (total === 0) caption = '今天还没有任务，从一件小事开始。';
  else if (percent === 100) caption = '全部完成。今天的时间，用得很漂亮。';
  else if (percent >= 60) caption = `已完成 ${done} 项，再向前一点，今天就可以收工。`;
  else if (doing > 0) caption = `还有 ${doing} 项正在进行，先把眼前这一件做好。`;
  else caption = `已完成 ${done} 项，从待办里挑一件开始吧。`;
  els.heroCaption.textContent = caption;

  els.heroBadge.dataset.active = doing > 0 ? 'true' : 'false';
  els.heroBadgeText.textContent = doing > 0
    ? `${doing} 项进行中`
    : (todo > 0 ? `${todo} 项待开始` : (total === 0 ? '等待开始' : '全部完成'));

  const doingList = getTasksByStatus('doing');
  const focusTask = doingList[0] || null;
  els.focusTitle.textContent = focusTask ? focusTask.title : '暂无进行中的任务，挑一件开始吧';
  els.focusJump.disabled = !focusTask;
  els.focusJump.dataset.taskId = focusTask ? focusTask.id : '';
}

/* ---------- 渲染：任务卡片与看板 ---------- */

function taskCardHTML(task, index) {
  const done = task.status === 'done';
  const priority = PRIORITY_LABEL[task.priority] || PRIORITY_LABEL.medium;
  const title = escapeHtml(task.title);
  const note = task.note ? `<p class="card-note">${escapeHtml(task.note)}</p>` : '';
  const tag = task.tag ? `<span class="tag">${escapeHtml(task.tag)}</span>` : '';
  return `
    <article class="task-card" data-id="${escapeHtml(task.id)}" data-status="${task.status}" tabindex="0" style="--ci:${index}" aria-label="${title}，${STATUS_LABEL[task.status]}">
      <div class="card-top">
        <button class="check-btn" type="button" data-action="toggle" aria-label="${done ? '恢复为待办' : '标记为已完成'}" aria-pressed="${done ? 'true' : 'false'}" title="${done ? '恢复为待办' : '标记完成'}">${ICON.check}</button>
        <div class="card-main">
          <h3 class="card-title">${title}</h3>
          ${note}
        </div>
        <button class="drag-handle" type="button" data-action="drag" aria-label="拖动任务；方向键左右切换状态，上下调整顺序" title="拖动，或使用方向键">${ICON.grip}</button>
      </div>
      <div class="card-foot">
        <div class="card-meta">
          ${tag}
          <span class="priority priority-${task.priority}"><i aria-hidden="true"></i>${priority}</span>
        </div>
        <div class="card-actions">
          <button class="card-action" type="button" data-action="edit" aria-label="编辑任务" title="编辑">${ICON.pencil}</button>
          <button class="card-action" type="button" data-action="delete" aria-label="删除任务" title="删除">${ICON.trash}</button>
        </div>
      </div>
    </article>`;
}

function updateColumnEmptyStates() {
  $$('.column', els.board).forEach((column) => {
    column.classList.toggle('has-tasks', !!column.querySelector('.task-card'));
  });
}

function captureRects() {
  const map = new Map();
  $$('.task-card:not(.drag-ghost)', els.board).forEach((card) => {
    map.set(card.dataset.id, card.getBoundingClientRect());
  });
  return map;
}

function playFlip(card, fromRect) {
  if (!fromRect || REDUCED_MOTION.matches) return;
  const toRect = card.getBoundingClientRect();
  const dx = fromRect.left - toRect.left;
  const dy = fromRect.top - toRect.top;
  if (Math.abs(dx) < 0.5 && Math.abs(dy) < 0.5) return;
  if (card._flipAnimation) card._flipAnimation.cancel();
  card._flipAnimation = card.animate(
    [{ transform: `translate(${dx}px, ${dy}px)` }, { transform: 'none' }],
    { duration: 420, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
  );
}

function playEnter(card) {
  if (REDUCED_MOTION.matches) return;
  card.animate(
    [
      { opacity: 0, transform: 'translateY(10px) scale(0.97)' },
      { opacity: 1, transform: 'none' }
    ],
    { duration: 360, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
  );
}

function renderBoard(options = {}) {
  const flipFrom = options.flipFrom || null;
  let globalIndex = 0;
  STATUSES.forEach((status) => {
    const listEl = $(`[data-list="${status}"]`, els.board);
    const countEl = $(`[data-count="${status}"]`, els.board);
    const items = getTasksByStatus(status);
    if (countEl) countEl.textContent = String(items.length);
    if (!listEl) return;
    listEl.innerHTML = items.map((task) => taskCardHTML(task, globalIndex++)).join('');
  });

  if (flipFrom) {
    $$('.task-card', els.board).forEach((card) => {
      const id = card.dataset.id;
      if (flipFrom.has(id)) playFlip(card, flipFrom.get(id));
      else playEnter(card);
    });
  }

  updateColumnEmptyStates();
}

function updateTagSuggestions() {
  if (!els.tagSuggestions) return;
  const tags = Array.from(new Set(tasks.map((task) => task.tag).filter(Boolean)));
  els.tagSuggestions.innerHTML = tags.map((tag) => `<option value="${escapeHtml(tag)}"></option>`).join('');
}

function renderAll(options = {}) {
  renderBoard(options);
  updateHero(options);
  updateTagSuggestions();
}

/* ---------- Toast 与朗读提示 ---------- */

let toastTimer = 0;
let toastActionHandler = null;

function hideToast() {
  window.clearTimeout(toastTimer);
  els.toast.classList.remove('is-open');
  els.toastAction.hidden = true;
  toastActionHandler = null;
}

function showToast(message, options = {}) {
  window.clearTimeout(toastTimer);
  els.toastMsg.textContent = message;
  if (options.label && typeof options.handler === 'function') {
    els.toastAction.textContent = options.label;
    els.toastAction.hidden = false;
    toastActionHandler = options.handler;
  } else {
    els.toastAction.hidden = true;
    toastActionHandler = null;
  }
  els.toast.classList.add('is-open');
  const duration = Number.isFinite(options.duration) ? options.duration : 3600;
  toastTimer = window.setTimeout(hideToast, duration);
}

function announce(message) {
  if (!els.liveRegion) return;
  els.liveRegion.textContent = '';
  window.setTimeout(() => {
    els.liveRegion.textContent = message;
  }, 30);
}

/* ---------- 弹窗与任务增删改 ---------- */

const modalState = {
  open: false,
  mode: 'create',
  taskId: null,
  returnFocus: null
};

function getRadioValue(name) {
  const checked = els.taskForm.querySelector(`input[name="${name}"]:checked`);
  return checked ? checked.value : '';
}

function setRadioValue(name, value) {
  const radio = els.taskForm.querySelector(`input[name="${name}"][value="${value}"]`);
  if (radio) radio.checked = true;
}

function openTaskModal(options = {}) {
  if (drawerState.open) closeDrawer({ restoreFocus: false });
  const mode = options.mode === 'edit' ? 'edit' : 'create';
  const status = STATUSES.includes(options.status) ? options.status : 'todo';
  const task = mode === 'edit' ? findTask(options.taskId) : null;
  if (mode === 'edit' && !task) return;

  modalState.mode = mode;
  modalState.taskId = task ? task.id : null;
  modalState.returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;

  els.taskForm.reset();
  els.titleField.classList.remove('has-error');
  els.titleError.textContent = '';

  if (task) {
    els.modalEyebrow.textContent = 'EDIT TASK';
    els.modalTitle.textContent = '编辑任务';
    els.modalSubmitText.textContent = '保存修改';
    els.taskTitleInput.value = task.title;
    els.taskNoteInput.value = task.note;
    els.taskTagInput.value = task.tag;
    setRadioValue('status', task.status);
    setRadioValue('priority', task.priority);
  } else {
    els.modalEyebrow.textContent = 'NEW TASK';
    els.modalTitle.textContent = '新建任务';
    els.modalSubmitText.textContent = '创建任务';
    setRadioValue('status', status);
    setRadioValue('priority', 'medium');
  }

  modalState.open = true;
  els.taskModal.inert = false;
  els.taskModal.classList.add('is-open');
  els.taskModal.setAttribute('aria-hidden', 'false');
  document.body.classList.add('no-scroll');

  window.requestAnimationFrame(() => {
    window.setTimeout(() => {
      if (!modalState.open) return;
      els.taskTitleInput.focus({ preventScroll: true });
      const length = els.taskTitleInput.value.length;
      try {
        els.taskTitleInput.setSelectionRange(length, length);
      } catch (error) { /* noop */ }
    }, 80);
  });
}

function closeTaskModal(options = {}) {
  if (!modalState.open) return;
  const restoreFocus = options.restoreFocus !== false;
  const returnFocus = modalState.returnFocus;
  modalState.open = false;
  modalState.mode = 'create';
  modalState.taskId = null;
  els.taskModal.classList.remove('is-open');
  els.taskModal.setAttribute('aria-hidden', 'true');
  els.taskModal.inert = true;
  if (!drawerState.open) document.body.classList.remove('no-scroll');

  if (restoreFocus) {
    window.setTimeout(() => {
      if (returnFocus && returnFocus.isConnected && !drawerState.open && !modalState.open) {
        returnFocus.focus({ preventScroll: true });
      } else if (!drawerState.open) {
        els.newTaskBtn.focus({ preventScroll: true });
      }
    }, 40);
  }
}

function insertAtStatusEnd(task) {
  let lastIndex = -1;
  tasks.forEach((item, index) => {
    if (item.status === task.status) lastIndex = index;
  });
  if (lastIndex === -1) tasks.push(task);
  else tasks.splice(lastIndex + 1, 0, task);
}

function moveTask(id, status, beforeId) {
  const index = tasks.findIndex((task) => task.id === id);
  if (index === -1) return null;
  const [task] = tasks.splice(index, 1);
  const previousStatus = task.status;
  task.status = status;
  if (status === 'done' && previousStatus !== 'done') task.completedAt = Date.now();
  if (status !== 'done') task.completedAt = null;

  let insertIndex = tasks.length;
  if (beforeId) {
    const beforeIndex = tasks.findIndex((item) => item.id === beforeId);
    if (beforeIndex !== -1) insertIndex = beforeIndex;
  } else {
    let lastIndex = -1;
    tasks.forEach((item, i) => {
      if (item.status === status) lastIndex = i;
    });
    if (lastIndex !== -1) insertIndex = lastIndex + 1;
  }
  tasks.splice(insertIndex, 0, task);
  return { task, previousStatus };
}

function focusCardElement(id, selector) {
  const card = document.querySelector(`.task-card[data-id="${cssEscape(id)}"]`);
  if (!card) return;
  const target = selector ? card.querySelector(selector) : card;
  if (target && typeof target.focus === 'function') target.focus({ preventScroll: true });
}

function handleTaskSubmit(event) {
  event.preventDefault();
  const title = els.taskTitleInput.value.trim();
  if (!title) {
    els.titleField.classList.add('has-error');
    els.titleError.textContent = '给任务起个名字吧';
    els.taskTitleInput.focus({ preventScroll: true });
    return;
  }

  const note = els.taskNoteInput.value.trim();
  const tag = els.taskTagInput.value.trim().replace(/^#/, '').slice(0, 14);
  const status = STATUSES.includes(getRadioValue('status')) ? getRadioValue('status') : 'todo';
  const priority = ['low', 'medium', 'high'].includes(getRadioValue('priority')) ? getRadioValue('priority') : 'medium';

  const wasEdit = modalState.mode === 'edit';
  const editingId = modalState.taskId;
  const before = captureRects();
  closeTaskModal({ restoreFocus: false });

  let focusId = editingId;
  if (wasEdit) {
    const task = findTask(editingId);
    if (!task) return;
    const previousStatus = task.status;
    task.title = title;
    task.note = note;
    task.tag = tag;
    task.priority = priority;
    task.status = status;
    if (status === 'done' && previousStatus !== 'done') task.completedAt = Date.now();
    if (status !== 'done') task.completedAt = null;
    if (status !== previousStatus) {
      const index = tasks.indexOf(task);
      tasks.splice(index, 1);
      insertAtStatusEnd(task);
    }
  } else {
    const task = {
      id: uid(),
      title,
      note,
      tag,
      priority,
      status,
      createdAt: Date.now(),
      completedAt: status === 'done' ? Date.now() : null
    };
    insertAtStatusEnd(task);
    focusId = task.id;
  }

  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  if (focusId) focusCardElement(focusId);

  const stats = computeStats();
  showToast(wasEdit ? '修改已保存' : '任务已创建', { duration: 2200 });
  announce(`${wasEdit ? '已保存任务' : '已创建任务'}：${title}，今日完成度 ${stats.percent}%`);
}

function toggleTaskDone(id) {
  const task = findTask(id);
  if (!task) return;
  const target = task.status === 'done' ? 'todo' : 'done';
  const before = captureRects();
  const result = moveTask(id, target, null);
  if (!result) return;
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  focusCardElement(id, '.check-btn');
  const stats = computeStats();
  const message = target === 'done'
    ? `已完成：${task.title}，今日完成度 ${stats.percent}%`
    : `已恢复为待办：${task.title}`;
  announce(message);
}

let lastDeleted = null;

function deleteTask(id) {
  const index = tasks.findIndex((task) => task.id === id);
  if (index === -1) return;
  const [removed] = tasks.splice(index, 1);
  lastDeleted = { task: removed, index };
  const before = captureRects();
  // 先记录其他卡片位置，再渲染
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();

  showToast(`已删除「${truncate(removed.title, 18)}」`, {
    label: '撤销',
    handler: undoDelete,
    duration: 6000
  });
  announce(`已删除任务：${removed.title}。可以点击撤销恢复。`);
}

function undoDelete() {
  if (!lastDeleted) return;
  const { task, index } = lastDeleted;
  lastDeleted = null;
  const before = captureRects();
  tasks.splice(Math.min(index, tasks.length), 0, task);
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  hideToast();
  focusCardElement(task.id);
  showToast('任务已恢复', { duration: 2200 });
  announce(`已恢复任务：${task.title}`);
}

function trapFocus(container, event) {
  if (event.key !== 'Tab') return;
  const focusables = $$('button:not([disabled]), [href], input:not([disabled]), textarea:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])', container)
    .filter((el) => !el.hasAttribute('hidden') && el.getClientRects().length > 0);
  if (!focusables.length) return;
  const first = focusables[0];
  const last = focusables[focusables.length - 1];
  if (event.shiftKey && (document.activeElement === first || !container.contains(document.activeElement))) {
    event.preventDefault();
    last.focus();
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault();
    first.focus();
  }
}

/* ---------- 拖拽（Pointer Events + FLIP） ---------- */

const DRAG_THRESHOLD = 5;
let dragState = null;
let lastDragEnd = 0;

function handleBoardPointerDown(event) {
  if (event.pointerType === 'mouse' && event.button !== 0) return;
  const card = event.target.closest('.task-card');
  if (!card) return;
  const handle = event.target.closest('.drag-handle');
  const interactive = event.target.closest('button, a, input, textarea, select');
  if (interactive && !handle) return;
  if (!handle && event.pointerType !== 'mouse') return;
  if (dragState) return;

  dragState = {
    id: card.dataset.id,
    pointerId: event.pointerId,
    card,
    handle,
    fromHandle: !!handle,
    startX: event.clientX,
    startY: event.clientY,
    lastX: event.clientX,
    lastY: event.clientY,
    started: false,
    ghost: null,
    currentColumn: null,
    raf: 0
  };

  window.addEventListener('pointermove', handleDragMove, { passive: false });
  window.addEventListener('pointerup', handleDragEnd);
  window.addEventListener('pointercancel', handleDragCancel);
  window.addEventListener('blur', handleDragCancel);
  if (handle) handle.focus({ preventScroll: true });
}

function startDrag(event) {
  const ds = dragState;
  if (!ds) return;
  const card = ds.card;
  const rect = card.getBoundingClientRect();
  ds.started = true;

  const ghost = card.cloneNode(true);
  ghost.classList.add('drag-ghost');
  ghost.classList.remove('is-dragging', 'just-moved');
  ghost.removeAttribute('tabindex');
  ghost.setAttribute('aria-hidden', 'true');
  ghost.style.left = rect.left + 'px';
  ghost.style.top = rect.top + 'px';
  ghost.style.width = rect.width + 'px';
  ghost.style.height = rect.height + 'px';
  $$('button', ghost).forEach((btn) => { btn.tabIndex = -1; });
  document.body.appendChild(ghost);
  ds.ghost = ghost;

  card.classList.add('is-dragging');
  card.setAttribute('aria-grabbed', 'true');
  document.body.classList.add('is-dragging');
  ds.currentColumn = card.closest('.column');
  if (ds.currentColumn) ds.currentColumn.classList.add('is-drop-target');
  updateGhostPosition(event.clientX, event.clientY);
}

function updateGhostPosition(x, y) {
  if (!dragState || !dragState.ghost) return;
  const dx = x - dragState.startX;
  const dy = y - dragState.startY;
  dragState.ghost.style.transform = `translate3d(${dx}px, ${dy}px, 0) rotate(1.6deg) scale(1.02)`;
}

function handleDragMove(event) {
  if (!dragState || event.pointerId !== dragState.pointerId) return;
  const ds = dragState;
  ds.lastX = event.clientX;
  ds.lastY = event.clientY;

  if (!ds.started) {
    const distance = Math.hypot(event.clientX - ds.startX, event.clientY - ds.startY);
    if (distance < DRAG_THRESHOLD) return;
    startDrag(event);
  }
  if (!ds.started) return;
  event.preventDefault();

  if (ds.raf) return;
  ds.raf = window.requestAnimationFrame(() => {
    if (!dragState || dragState !== ds || !ds.started) return;
    ds.raf = 0;
    updateGhostPosition(ds.lastX, ds.lastY);
    updateDropTarget(ds.lastX, ds.lastY);
    autoScrollDuringDrag(ds.lastX, ds.lastY);
  });
}

function updateDropTarget(x, y) {
  const ds = dragState;
  if (!ds || !ds.started) return;
  const columns = $$('.column', els.board);
  if (!columns.length) return;
  const boardRect = els.board.getBoundingClientRect();

  let col = null;
  if (y > boardRect.top - 90 && y < boardRect.bottom + 150) {
    col = columns.find((candidate) => {
      const r = candidate.getBoundingClientRect();
      return x >= r.left - 14 && x <= r.right + 14 && y >= r.top - 24 && y <= r.bottom + 28;
    }) || null;
    if (!col) {
      let best = null;
      let bestScore = Infinity;
      columns.forEach((candidate) => {
        const r = candidate.getBoundingClientRect();
        const dx = x < r.left ? r.left - x : (x > r.right ? x - r.right : 0);
        const dy = y < r.top ? r.top - y : (y > r.bottom ? y - r.bottom : 0);
        const score = dx * 1.4 + dy;
        if (score < bestScore) {
          bestScore = score;
          best = candidate;
        }
      });
      col = best;
    }
  }
  if (!col) return;

  if (col !== ds.currentColumn) {
    if (ds.currentColumn) ds.currentColumn.classList.remove('is-drop-target');
    ds.currentColumn = col;
    col.classList.add('is-drop-target');
  }

  const list = col.querySelector('.task-list');
  if (!list) return;
  const dragging = ds.card;
  const cards = $$('.task-card', list).filter((card) => card !== dragging);

  let before = null;
  for (const card of cards) {
    const r = card.getBoundingClientRect();
    if (y < r.top + r.height / 2) {
      before = card;
      break;
    }
  }

  if (dragging.parentElement === list) {
    const currentNext = dragging.nextElementSibling;
    if ((before && currentNext === before) || (!before && !currentNext)) return;
  }

  const affected = $$('.task-card', els.board).filter((card) => card !== dragging);
  const oldRects = new Map();
  affected.forEach((card) => oldRects.set(card, card.getBoundingClientRect()));

  if (before) list.insertBefore(dragging, before);
  else list.appendChild(dragging);

  columns.forEach((candidate) => {
    candidate.classList.toggle('has-tasks', !!candidate.querySelector('.task-card'));
  });

  if (REDUCED_MOTION.matches) return;
  affected.forEach((card) => {
    const oldRect = oldRects.get(card);
    if (!oldRect) return;
    const newRect = card.getBoundingClientRect();
    const dx = oldRect.left - newRect.left;
    const dy = oldRect.top - newRect.top;
    if (Math.abs(dx) < 0.5 && Math.abs(dy) < 0.5) return;
    if (card._flipAnimation) card._flipAnimation.cancel();
    card._flipAnimation = card.animate(
      [{ transform: `translate(${dx}px, ${dy}px)` }, { transform: 'none' }],
      { duration: 240, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
    );
  });
}

function autoScrollDuringDrag(x, y) {
  const vp = els.boardViewport;
  if (vp.scrollWidth > vp.clientWidth + 2) {
    const r = vp.getBoundingClientRect();
    if (x > r.right - 56 && x < r.right + 18) vp.scrollLeft += 16;
    else if (x < r.left + 56 && x > r.left - 18) vp.scrollLeft -= 16;
  }
  const maxScroll = document.documentElement.scrollHeight - window.innerHeight;
  if (maxScroll > 0) {
    if (y > window.innerHeight - 64) window.scrollBy(0, 14);
    else if (y < 64) window.scrollBy(0, -14);
  }
}

function cleanupDragSession(ds) {
  if (!ds) return;
  if (ds.raf) cancelAnimationFrame(ds.raf);
  if (ds.ghost) ds.ghost.remove();
  ds.card.classList.remove('is-dragging');
  ds.card.removeAttribute('aria-grabbed');
  document.body.classList.remove('is-dragging');
  $$('.column.is-drop-target', els.board).forEach((column) => column.classList.remove('is-drop-target'));
  window.removeEventListener('pointermove', handleDragMove);
  window.removeEventListener('pointerup', handleDragEnd);
  window.removeEventListener('pointercancel', handleDragCancel);
  window.removeEventListener('blur', handleDragCancel);
}

function handleDragEnd(event) {
  if (!dragState || event.pointerId !== dragState.pointerId) return;
  const ds = dragState;
  if (!ds.started) {
    cleanupDragSession(ds);
    dragState = null;
    return;
  }
  if (ds.raf) cancelAnimationFrame(ds.raf);

  const card = ds.card;
  const col = ds.currentColumn || card.closest('.column');
  const list = col.querySelector('.task-list');
  const status = col.dataset.status;
  if (card.parentElement !== list) list.appendChild(card);

  const nextCard = card.nextElementSibling && card.nextElementSibling.classList.contains('task-card')
    ? card.nextElementSibling
    : null;
  const beforeId = nextCard ? nextCard.dataset.id : null;
  const id = ds.id;

  if (ds.ghost) ds.ghost.remove();
  card.classList.remove('is-dragging');
  card.removeAttribute('aria-grabbed');
  document.body.classList.remove('is-dragging');
  $$('.column.is-drop-target', els.board).forEach((c) => c.classList.remove('is-drop-target'));
  window.removeEventListener('pointermove', handleDragMove);
  window.removeEventListener('pointerup', handleDragEnd);
  window.removeEventListener('pointercancel', handleDragCancel);
  window.removeEventListener('blur', handleDragCancel);
  dragState = null;
  lastDragEnd = performance.now();

  const liveRects = captureRects();
  const result = moveTask(id, status, beforeId);
  if (!result) {
    renderBoard();
    return;
  }
  saveTasks();
  renderBoard({ flipFrom: liveRects });
  updateHero();
  updateTagSuggestions();

  const movedCard = document.querySelector(`.task-card[data-id="${cssEscape(id)}"]`);
  if (movedCard) {
    movedCard.classList.add('just-moved');
    window.setTimeout(() => movedCard.classList.remove('just-moved'), 460);
    if (ds.fromHandle) {
      const handle = movedCard.querySelector('.drag-handle');
      if (handle) handle.focus({ preventScroll: true });
    }
  }

  if (result.previousStatus !== status) {
    announce(`已移动到${STATUS_LABEL[status]}：${result.task.title}`);
  } else {
    announce(`已调整顺序：${result.task.title}`);
  }
}

function handleDragCancel() {
  if (!dragState) return;
  const ds = dragState;
  cleanupDragSession(ds);
  dragState = null;
  lastDragEnd = performance.now();
  renderBoard();
  updateHero();
  updateColumnEmptyStates();
}

/* ---------- 键盘操作 ---------- */

function moveTaskByKeyboard(id, direction) {
  const task = findTask(id);
  if (!task) return;
  const index = STATUSES.indexOf(task.status);
  const nextIndex = index + direction;
  if (nextIndex < 0 || nextIndex >= STATUSES.length) return;
  const targetStatus = STATUSES[nextIndex];
  const before = captureRects();
  const result = moveTask(id, targetStatus, null);
  if (!result) return;
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  focusCardElement(id, '.drag-handle');
  announce(`已移动到${STATUS_LABEL[targetStatus]}：${task.title}`);
}

function reorderTaskByKeyboard(id, direction) {
  const task = findTask(id);
  if (!task) return;
  const siblings = getTasksByStatus(task.status);
  const position = siblings.findIndex((item) => item.id === id);
  const targetPosition = position + direction;
  if (position === -1 || targetPosition < 0 || targetPosition >= siblings.length) return;
  let beforeId = null;
  if (direction < 0) beforeId = siblings[targetPosition].id;
  else beforeId = siblings[targetPosition + 1] ? siblings[targetPosition + 1].id : null;

  const before = captureRects();
  moveTask(id, task.status, beforeId);
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  focusCardElement(id, '.drag-handle');
  announce(`已调整顺序：${task.title}`);
}

function handleBoardKeydown(event) {
  const card = event.target.closest('.task-card');
  if (!card) return;
  const id = card.dataset.id;
  const handle = event.target.closest('.drag-handle');

  if (handle) {
    if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(event.key)) return;
    event.preventDefault();
    if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
      moveTaskByKeyboard(id, event.key === 'ArrowLeft' ? -1 : 1);
    } else {
      reorderTaskByKeyboard(id, event.key === 'ArrowUp' ? -1 : 1);
    }
    return;
  }

  if (event.target === card && (event.key === 'Enter' || event.key === ' ')) {
    event.preventDefault();
    openTaskModal({ mode: 'edit', taskId: id });
  }
}

function handleBoardClick(event) {
  if (performance.now() - lastDragEnd < 280) return;
  const actionEl = event.target.closest('[data-action]');
  const card = event.target.closest('.task-card');
  if (!card) return;
  const id = card.dataset.id;
  if (!actionEl) {
    openTaskModal({ mode: 'edit', taskId: id });
    return;
  }
  const action = actionEl.dataset.action;
  if (action === 'toggle') toggleTaskDone(id);
  else if (action === 'edit') openTaskModal({ mode: 'edit', taskId: id });
  else if (action === 'delete') deleteTask(id);
}

function pulseColumn(status) {
  const col = $(`.column[data-status="${status}"]`, els.board);
  if (!col) return;
  col.classList.remove('is-pulse');
  void col.offsetWidth;
  col.classList.add('is-pulse');
  window.setTimeout(() => col.classList.remove('is-pulse'), 760);
}

/* ==========================================================================
   NewAI 集成：配置、连接探测、SSE 流式对话、待办提取
   ========================================================================== */

function defaultApiBase() {
  const queryBase = normalizeBase(new URLSearchParams(window.location.search).get('api'));
  if (queryBase) return queryBase;
  const { protocol, port, pathname, origin } = window.location;
  if (protocol.startsWith('http')) {
    // 直接部署在 newai 静态资源下（/workbench/）或本机 8080 时，默认走同源接口
    if (port === '8080' || protocol === 'https:' || /\/workbench(\/|$)/.test(pathname)) {
      return origin;
    }
  }
  return 'http://localhost:8080';
}

function createMemoryId() {
  return String(Math.floor(100000000 + Math.random() * 900000000));
}

function saveAiConfig(config) {
  safeStorageSet(AI_CONFIG_KEY, JSON.stringify(config));
}

function loadAiConfig() {
  const defaults = { apiBase: defaultApiBase(), memoryId: createMemoryId() };
  const queryBase = normalizeBase(new URLSearchParams(window.location.search).get('api'));
  let config = { ...defaults };
  const raw = safeStorageGet(AI_CONFIG_KEY);
  if (raw) {
    try {
      const parsed = JSON.parse(raw);
      config = {
        apiBase: normalizeBase(parsed.apiBase) || defaults.apiBase,
        memoryId: /^\d{1,18}$/.test(String(parsed.memoryId)) ? String(parsed.memoryId) : defaults.memoryId
      };
    } catch (error) {
      config = { ...defaults };
    }
  }
  if (queryBase) config.apiBase = queryBase;
  saveAiConfig(config);
  return config;
}

let aiConfig = loadAiConfig();

/* ==========================================================================
   账号与云端同步：JWT 鉴权、任务同步、登录弹窗
   ========================================================================== */

function updateEndpointHint() {
  const loggedIn = !!authState.token;
  if (els.endpointHint) els.endpointHint.textContent = `${aiConfig.apiBase}/api/ai/chat`;
  if (els.settingsHint) {
    els.settingsHint.innerHTML = loggedIn
      ? '已登录：POST <code>/api/ai/chat</code>，会话归属当前账号，memoryId 由会话 id 在服务端派生。'
      : '游客模式：服务端自动签发 guestId 与游客 JWT，仍走带鉴权的 POST <code>/api/ai/chat</code>；登录后可使用个人知识库与任务云同步。';
  }
  if (els.memoryIdInput) {
    const field = els.memoryIdInput.closest('.field');
    if (field) field.hidden = true;
    els.memoryIdInput.disabled = true;
  }
}

function applyAiStatus(state) {
  [els.aiStatusDot, els.drawerStatusDot].forEach((dot) => {
    if (dot) dot.dataset.state = state;
  });
  if (state === 'online') {
    drawerState.online = true;
    const host = aiConfig.apiBase.replace(/^https?:\/\//, '');
    els.drawerStatusText.textContent = `已连接 · ${host}`;
    els.openAiBtn.title = 'NewAI 服务在线';
  } else if (state === 'offline') {
    drawerState.online = false;
    els.drawerStatusText.textContent = '未连接 · 可在设置中修改地址';
    els.openAiBtn.title = 'NewAI 服务未连接，点击打开助手';
  } else {
    els.drawerStatusText.textContent = '正在检测服务…';
    els.openAiBtn.title = '正在检测 NewAI 服务';
  }
}

async function probeNewAI(silent = false) {
  if (drawerState.probing) return drawerState.online;
  drawerState.probing = true;
  if (!silent) applyAiStatus('checking');
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), 2600);
  let online = false;
  try {
    await fetch(`${aiConfig.apiBase}/`, {
      method: 'GET',
      mode: 'no-cors',
      cache: 'no-store',
      signal: controller.signal
    });
    online = true;
  } catch (error) {
    online = false;
  } finally {
    window.clearTimeout(timer);
    drawerState.probing = false;
  }
  if (!drawerState.busy) applyAiStatus(online ? 'online' : 'offline');
  return online;
}

function openDrawer() {
  if (modalState.open) closeTaskModal({ restoreFocus: false });
  drawerState.open = true;
  els.aiDrawer.inert = false;
  els.aiDrawer.classList.add('is-open');
  els.aiDrawer.setAttribute('aria-hidden', 'false');
  els.drawerBackdrop.classList.add('is-open');
  els.openAiBtn.setAttribute('aria-expanded', 'true');
  document.body.classList.add('no-scroll');
  probeNewAI(true);
  if (conversationState.loadedOwner !== currentOwnerKey()) {
    resetConversationState();
  }
  resetConversationMessages();
  loadConversations();
  window.setTimeout(() => {
    if (drawerState.open) els.aiInput.focus({ preventScroll: true });
  }, 320);
}

function closeDrawer(options = {}) {
  if (!drawerState.open) return;
  drawerState.open = false;
  if (drawerState.busy && drawerState.abortController) drawerState.abortController.abort();
  els.aiDrawer.classList.remove('is-open');
  els.aiDrawer.setAttribute('aria-hidden', 'true');
  els.aiDrawer.inert = true;
  els.drawerBackdrop.classList.remove('is-open');
  els.openAiBtn.setAttribute('aria-expanded', 'false');
  if (!modalState.open) document.body.classList.remove('no-scroll');
  if (options.restoreFocus !== false) els.openAiBtn.focus({ preventScroll: true });
}

function toggleSettings(force) {
  const willOpen = typeof force === 'boolean' ? force : els.aiSettings.hidden;
  els.aiSettings.hidden = !willOpen;
  els.aiSettingsBtn.setAttribute('aria-expanded', willOpen ? 'true' : 'false');
  if (willOpen) {
    els.apiBaseInput.value = aiConfig.apiBase;
    els.memoryIdInput.value = aiConfig.memoryId;
    updateEndpointHint();
    window.setTimeout(() => {
      if (!els.aiSettings.hidden) {
        els.apiBaseInput.focus({ preventScroll: true });
        els.apiBaseInput.select();
      }
    }, 40);
  }
}

function applySettings() {
  const base = normalizeBase(els.apiBaseInput.value);
  if (!base) {
    showToast('请输入有效的 http(s) 后端地址');
    els.apiBaseInput.focus({ preventScroll: true });
    return;
  }
  const changed = base !== aiConfig.apiBase;
  aiConfig = { apiBase: base, memoryId: aiConfig.memoryId || createMemoryId() };
  saveAiConfig(aiConfig);
  if (changed) {
    clearGuestState();
    resetConversationState();
    if (drawerState.open) loadConversations();
  }
  updateEndpointHint();
  toggleSettings(false);
  probeNewAI(false);
  showToast('NewAI 接口设置已更新', { duration: 2400 });
}

function resetSettings() {
  aiConfig = { apiBase: defaultApiBase(), memoryId: createMemoryId() };
  saveAiConfig(aiConfig);
  updateEndpointHint();
  els.apiBaseInput.value = aiConfig.apiBase;
  els.memoryIdInput.value = aiConfig.memoryId;
  clearGuestState();
  resetConversationState();
  probeNewAI(false);
  showToast('已恢复默认接口设置', { duration: 2400 });
}

/* ---------- 安全的轻量 Markdown 渲染 ---------- */

function parseExtractedItems(text) {
  const items = [];
  const seen = new Set();
  const lines = String(text || '').replace(/\r\n/g, '\n').split('\n');
  for (const raw of lines) {
    const line = raw.trim();
    const match = line.match(/^(?:\d+[.、)]|[-*•])\s+(.+)$/);
    if (!match) continue;
    const cleaned = match[1].replace(/[*_`~]/g, '').trim();
    if (cleaned.length < 2) continue;

    let title = cleaned;
    let note = '';
    const splitMatch = cleaned.match(/^(.{2,42}?)\s*(?:——|—|–|\s-\s|：|:)\s*(.+)$/);
    if (splitMatch) {
      title = splitMatch[1].trim();
      note = splitMatch[2].trim();
    }
    title = title.replace(/^["“”'「」]+|["“”'「」]+$/g, '').trim();
    if (!title) continue;
    if (title.length > 48) {
      if (!note) note = cleaned;
      title = title.slice(0, 48).trim();
    }
    if (note.length > 120) note = note.slice(0, 117) + '…';
    const key = title.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    items.push({ title, note });
    if (items.length >= 8) break;
  }
  return items;
}

function addExtractedTasks(items) {
  const existingTitles = new Set(tasks.map((task) => task.title.trim().toLowerCase()));
  const fresh = items.filter((item) => !existingTitles.has(item.title.trim().toLowerCase()));
  if (!fresh.length) {
    showToast('这些待办已经在看板里了');
    return 0;
  }
  const before = captureRects();
  const now = Date.now();
  fresh.forEach((item, index) => {
    insertAtStatusEnd({
      id: uid(),
      title: item.title.slice(0, 60),
      note: (item.note || '').slice(0, 180),
      status: 'todo',
      priority: 'medium',
      tag: 'NewAI',
      createdAt: now + index,
      completedAt: null
    });
  });
  saveTasks();
  renderBoard({ flipFrom: before });
  updateHero();
  updateTagSuggestions();
  pulseColumn('todo');
  if (els.boardViewport.scrollWidth > els.boardViewport.clientWidth + 2) {
    els.boardViewport.scrollTo({ left: 0, behavior: REDUCED_MOTION.matches ? 'auto' : 'smooth' });
  }
  showToast(`已从 NewAI 添加 ${fresh.length} 条待办`, { duration: 3200 });
  announce(`已从 NewAI 添加 ${fresh.length} 条待办`);
  return fresh.length;
}

/* ---------- 对话界面 ---------- */

function scrollMessagesToBottom(force = false) {
  const box = els.aiMessages;
  if (!box) return;
  const nearBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 140;
  if (force || nearBottom) box.scrollTop = box.scrollHeight;
}

function hideWelcome() {
  if (els.aiWelcome && !els.aiWelcome.hidden) els.aiWelcome.hidden = true;
}

function appendUserMessage(text) {
  hideWelcome();
  const wrap = document.createElement('div');
  wrap.className = 'ai-msg user';
  const body = document.createElement('div');
  body.className = 'msg-body';
  const bubble = document.createElement('div');
  bubble.className = 'bubble';
  bubble.textContent = text;
  body.appendChild(bubble);
  wrap.appendChild(body);
  els.aiMessages.appendChild(wrap);
  scrollMessagesToBottom(true);
  return wrap;
}

function appendAssistantMessage() {
  hideWelcome();
  const wrap = document.createElement('div');
  wrap.className = 'ai-msg assistant';
  const avatar = document.createElement('span');
  avatar.className = 'ai-msg-avatar';
  avatar.setAttribute('aria-hidden', 'true');
  avatar.innerHTML = ICON.spark;
  const body = document.createElement('div');
  body.className = 'msg-body';
  const bubble = document.createElement('div');
  bubble.className = 'bubble';
  bubble.innerHTML = '<span class="typing-dots" aria-label="正在思考"><i></i><i></i><i></i></span>';
  body.appendChild(bubble);
  wrap.appendChild(avatar);
  wrap.appendChild(body);
  els.aiMessages.appendChild(wrap);
  scrollMessagesToBottom(true);
  return {
    role: 'assistant',
    text: '',
    status: 'streaming',
    el: wrap,
    body,
    bubble,
    textEl: null,
    actionsEl: null,
    raf: 0
  };
}

function ensureAssistantTextEl(msg) {
  if (!msg.textEl) {
    msg.textEl = document.createElement('div');
    msg.textEl.className = 'msg-text';
    msg.bubble.innerHTML = '';
    msg.bubble.appendChild(msg.textEl);
  }
}

function scheduleAssistantRender(msg) {
  if (msg.raf) return;
  msg.raf = window.requestAnimationFrame(() => {
    msg.raf = 0;
    ensureAssistantTextEl(msg);
    msg.textEl.innerHTML = renderMarkdown(msg.text) + (msg.status === 'streaming' ? '<span class="stream-caret" aria-hidden="true"></span>' : '');
    scrollMessagesToBottom(false);
  });
}

async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch (error) {
    try {
      const ta = document.createElement('textarea');
      ta.value = text;
      ta.setAttribute('readonly', '');
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      document.body.appendChild(ta);
      ta.select();
      const ok = document.execCommand('copy');
      ta.remove();
      return ok;
    } catch (fallbackError) {
      return false;
    }
  }
}

function finalizeAssistantMessage(msg, options = {}) {
  if (msg.status !== 'streaming') return;
  const stopped = !!options.stopped;
  if (msg.raf) {
    cancelAnimationFrame(msg.raf);
    msg.raf = 0;
  }
  msg.status = stopped ? 'stopped' : 'done';
  ensureAssistantTextEl(msg);

  let displayText = msg.text;
  if (stopped) displayText = displayText.trim() ? `${displayText}\n\n_已停止生成_` : '_已停止生成_';
  else if (!displayText.trim()) displayText = '_NewAI 没有返回内容，请稍后重试。_';
  msg.textEl.innerHTML = renderMarkdown(displayText);
  msg.bubble.classList.remove('is-typing');

  const actions = document.createElement('div');
  actions.className = 'msg-actions';

  if (msg.text.trim()) {
    const copyBtn = document.createElement('button');
    copyBtn.type = 'button';
    copyBtn.className = 'msg-action';
    copyBtn.innerHTML = `${ICON.copy}<span>复制</span>`;
    copyBtn.addEventListener('click', async () => {
      const ok = await copyText(msg.text);
      const label = copyBtn.querySelector('span');
      if (label) label.textContent = ok ? '已复制' : '复制失败';
      window.setTimeout(() => { if (label) label.textContent = '复制'; }, 1800);
    });
    actions.appendChild(copyBtn);

    const items = parseExtractedItems(msg.text);
    if (items.length) {
      const extractBtn = document.createElement('button');
      extractBtn.type = 'button';
      extractBtn.className = 'msg-action primary';
      extractBtn.innerHTML = `${ICON.plus}<span>提取为待办 · ${items.length}</span>`;
      extractBtn.addEventListener('click', () => {
        const added = addExtractedTasks(items);
        extractBtn.disabled = true;
        extractBtn.classList.remove('primary');
        const label = extractBtn.querySelector('span');
        if (label) label.textContent = added > 0 ? `已添加 ${added} 条待办` : '已全部添加';
      });
      actions.appendChild(extractBtn);
    }
  }

  if (actions.childElementCount) {
    msg.actionsEl = actions;
    msg.body.appendChild(actions);
  }
  scrollMessagesToBottom(false);
}

function showAiNotice(title, lines, options = {}) {
  hideWelcome();
  const wrap = document.createElement('div');
  wrap.className = 'ai-msg assistant';
  const avatar = document.createElement('span');
  avatar.className = 'ai-msg-avatar';
  avatar.setAttribute('aria-hidden', 'true');
  avatar.innerHTML = ICON.spark;
  const body = document.createElement('div');
  body.className = 'msg-body';
  const notice = document.createElement('div');
  notice.className = 'ai-notice';
  const heading = document.createElement('div');
  heading.className = 'notice-title';
  heading.textContent = title;
  notice.appendChild(heading);
  lines.forEach((line) => {
    const p = document.createElement('p');
    p.innerHTML = line;
    notice.appendChild(p);
  });
  const actions = document.createElement('div');
  actions.className = 'notice-actions';
  if (options.settings) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'msg-action primary';
    btn.textContent = '打开接口设置';
    btn.addEventListener('click', () => {
      toggleSettings(true);
      if (drawerState.open) window.setTimeout(() => els.apiBaseInput.focus({ preventScroll: true }), 80);
    });
    actions.appendChild(btn);
  }
  if (options.login) {
    const loginBtn = document.createElement('button');
    loginBtn.type = 'button';
    loginBtn.className = 'msg-action primary';
    loginBtn.textContent = '登录账号';
    loginBtn.addEventListener('click', () => openAuthModal('login'));
    actions.appendChild(loginBtn);
  }
  if (options.retry) {
    const retryBtn = document.createElement('button');
    retryBtn.type = 'button';
    retryBtn.className = 'msg-action';
    retryBtn.textContent = '重新检测';
    retryBtn.addEventListener('click', () => {
      probeNewAI(false);
      showToast('正在重新检测 NewAI 服务');
    });
    actions.appendChild(retryBtn);
  }
  if (actions.childElementCount) notice.appendChild(actions);
  body.appendChild(notice);
  wrap.appendChild(avatar);
  wrap.appendChild(body);
  els.aiMessages.appendChild(wrap);
  scrollMessagesToBottom(true);
}

function showConnectionNotice(base) {
  showAiNotice('暂时连不上 NewAI 服务', [
    '请确认 newai 后端已经启动（默认端口 8080），或检查下方接口地址是否正确。',
    `当前接口：<code>${escapeHtml(base)}/api/ai/chat</code>`,
    '启动命令：<code>./mvnw spring-boot:run</code>'
  ], { settings: true, retry: true });
}

function updateComposeState() {
  const busy = drawerState.busy;
  els.aiSendBtn.classList.toggle('is-stop', busy);
  els.aiSendBtn.innerHTML = busy ? ICON.stop : ICON.send;
  els.aiSendBtn.setAttribute('aria-label', busy ? '停止生成' : '发送消息');
  els.aiSendBtn.title = busy ? '停止生成' : '发送';
  els.aiSendBtn.disabled = !busy && !els.aiInput.value.trim();
  $$('button', els.quickPrompts).forEach((btn) => { btn.disabled = busy; });
}

function autoGrowInput() {
  els.aiInput.style.height = 'auto';
  els.aiInput.style.height = `${Math.min(els.aiInput.scrollHeight, 124)}px`;
}

function finishBusy() {
  drawerState.busy = false;
  drawerState.abortController = null;
  updateComposeState();
}

async function sendAiMessage(text, options = {}) {
  const requestText = String(text || '').trim();
  if (!requestText || drawerState.busy) return;
  const displayText = options.displayText || requestText;

  appendUserMessage(displayText);
  els.aiInput.value = '';
  autoGrowInput();
  const msg = appendAssistantMessage();
  drawerState.busy = true;
  updateComposeState();

  const controller = new AbortController();
  drawerState.abortController = controller;
  const url = `${aiConfig.apiBase}/api/ai/chat`;

  let response;
  try {
    response = await chatApiFetch('/api/ai/chat', {
      method: 'POST',
      headers: { Accept: 'text/event-stream' },
      body: JSON.stringify({
        conversationId: conversationState.currentId || null,
        message: requestText
      }),
      signal: controller.signal
    });
  } catch (error) {
    finishBusy();
    if (error && error.name === 'AbortError') {
      finalizeAssistantMessage(msg, { stopped: true });
    } else {
      msg.el.remove();
      applyAiStatus('offline');
      showConnectionNotice(aiConfig.apiBase);
    }
    return;
  }

  if (!response.ok) {
    finishBusy();
    msg.el.remove();
    if (response.status === 401) {
      if (authState.token) {
        handleSessionExpired();
        showAiNotice('需要重新登录', [
          '登录状态已过期，请重新登录后继续使用账号绑定的 AI 助手。',
          `当前接口：<code>${escapeHtml(url)}</code>`
        ], { login: true });
      } else {
        showAiNotice('游客会话创建失败', [
          '无法从服务端获取游客凭证，请确认 newai 后端已启动并允许访客接口。',
          `当前接口：<code>${escapeHtml(url)}</code>`
        ], { retry: true, settings: true });
      }
      return;
    }
    let errorMessage = '';
    try {
      const errorBody = await response.json();
      errorMessage = errorBody && errorBody.error ? errorBody.error : '';
    } catch (error) {
      errorMessage = '';
    }
    showAiNotice(`NewAI 返回了 ${response.status}`, [
      errorMessage ? escapeHtml(errorMessage) : '请求没有成功，请检查 newai 后端日志或稍后重试。',
      `当前接口：<code>${escapeHtml(url)}</code>`
    ], { settings: true, retry: true });
    return;
  }

  applyAiStatus('online');

  try {
    if (!response.body) throw new Error('浏览器不支持流式读取');
    const reader = response.body.getReader();
    const decoder = new TextDecoder('utf-8');
    let buffer = '';
    let gotDone = false;
    const handleParsed = (parsed) => {
      if (!parsed) return;
      if (parsed.event === 'token') {
        msg.text += decodeTokenData(parsed.data);
        scheduleAssistantRender(msg);
      } else if (parsed.event === 'conversation') {
        try {
          const info = JSON.parse(parsed.data);
          if (info && info.id) {
            const existing = conversationState.list.find((item) => item.id === info.id);
            const updated = {
              id: info.id,
              title: info.title || (existing && existing.title) || '新对话',
              createdAt: (existing && existing.createdAt) || new Date().toISOString(),
              updatedAt: new Date().toISOString()
            };
            conversationState.list = [updated, ...conversationState.list.filter((item) => item.id !== info.id)];
            conversationState.currentId = info.id;
            conversationState.loadedOwner = currentOwnerKey();
            persistCurrentConversation();
            renderConversationSelect();
          }
        } catch (error) {
          /* noop */
        }
      } else if (parsed.event === 'replace') {
        try {
          msg.text = JSON.parse(parsed.data);
        } catch (error) {
          msg.text = parsed.data;
        }
        scheduleAssistantRender(msg);
      } else if (parsed.event === 'done') {
        gotDone = true;
      } else if (parsed.event === 'error') {
        throw new Error(parsed.data || 'stream error');
      }
    };

    while (true) {
      const chunk = await reader.read();
      if (chunk.done) break;
      buffer += decoder.decode(chunk.value, { stream: true }).replace(/\r\n/g, '\n');
      let boundary = buffer.indexOf('\n\n');
      while (boundary !== -1) {
        const frame = buffer.slice(0, boundary);
        buffer = buffer.slice(boundary + 2);
        handleParsed(parseSseFrame(frame));
        boundary = buffer.indexOf('\n\n');
      }
      if (gotDone) {
        try { reader.cancel(); } catch (error) { /* noop */ }
        break;
      }
    }

    if (buffer.trim()) handleParsed(parseSseFrame(buffer));

    finishBusy();
    finalizeAssistantMessage(msg, { stopped: false });
  } catch (error) {
    finishBusy();
    if (error && error.name === 'AbortError') {
      finalizeAssistantMessage(msg, { stopped: true });
    } else if (msg.text) {
      msg.text += '\n\n_连接中断，以上为已生成内容_';
      finalizeAssistantMessage(msg, { stopped: false });
    } else {
      msg.el.remove();
      showAiNotice('流式连接中断', [
        '连接在生成回答前断开了，请确认 newai 后端仍在运行。',
        `当前接口：<code>${escapeHtml(url)}</code>`
      ], { settings: true, retry: true });
      probeNewAI(true);
    }
  }
}

function buildTaskContext() {
  const lines = [];
  STATUSES.forEach((status) => {
    const list = getTasksByStatus(status);
    if (!list.length) return;
    lines.push(`【${STATUS_LABEL[status]}】`);
    list.forEach((task, index) => {
      const note = task.note ? `（${task.note}）` : '';
      const tag = task.tag ? ` #${task.tag}` : '';
      lines.push(`${index + 1}. ${task.title}${note}${tag}`);
    });
  });
  return lines.join('\n') || '（今天还没有任务）';
}

const QUICK_ACTIONS = {
  breakdown: {
    display: '帮我拆解今天的任务',
    build: () => `你是我今日工作台的助理。下面是我今天的任务：\n${buildTaskContext()}\n\n请用中文，把「待办」和「进行中」的任务拆解成 3–5 个今天可以完成的具体行动。严格按编号列表输出，每条格式为「1. 行动标题 — 一句话说明」，不要输出其他编号列表，也不要重复我已有的任务标题。`
  },
  prioritize: {
    display: '帮我排一下今天的优先级',
    build: () => `你是我今日工作台的助理。下面是我今天的任务：\n${buildTaskContext()}\n\n请用中文帮我排一下今天的执行顺序：先做什么、后做什么，并说明理由。用编号列表列出 3–5 条行动建议，每条格式为「1. 行动标题 — 一句话理由」。`
  },
  review: {
    display: '帮我做一次今日复盘',
    build: () => `你是我今日工作台的助理。下面是我今天的任务：\n${buildTaskContext()}\n\n请用中文做一次简短的今日复盘：1）总结目前的进度与亮点；2）指出可能的卡点；3）给出接下来 2–3 个具体建议。保持简洁、有温度，控制在 200 字以内。`
  }
};

/* ---------- 事件绑定与启动 ---------- */

function handleSendClick() {
  if (drawerState.busy) {
    if (drawerState.abortController) drawerState.abortController.abort();
    return;
  }
  const value = els.aiInput.value.trim();
  if (!value) return;
  sendAiMessage(value);
}

function handleFocusJump() {
  const id = els.focusJump.dataset.taskId;
  if (!id) return;
  const card = document.querySelector(`.task-card[data-id="${cssEscape(id)}"]`);
  if (!card) return;
  const col = card.closest('.column');
  if (col && els.boardViewport.scrollWidth > els.boardViewport.clientWidth + 2) {
    const viewportRect = els.boardViewport.getBoundingClientRect();
    const colRect = col.getBoundingClientRect();
    const delta = colRect.left - viewportRect.left - 6;
    els.boardViewport.scrollBy({ left: delta, behavior: REDUCED_MOTION.matches ? 'auto' : 'smooth' });
  }
  card.scrollIntoView({ behavior: REDUCED_MOTION.matches ? 'auto' : 'smooth', block: 'center', inline: 'nearest' });
  pulseColumn('doing');
  card.classList.remove('just-moved');
  window.setTimeout(() => {
    card.classList.add('just-moved');
    window.setTimeout(() => card.classList.remove('just-moved'), 460);
  }, 120);
}

function bindEvents() {
  els.newTaskBtn.addEventListener('click', () => openTaskModal({ mode: 'create', status: 'todo' }));
  els.modalCloseBtn.addEventListener('click', () => closeTaskModal());
  els.modalCancelBtn.addEventListener('click', () => closeTaskModal());
  const modalBackdrop = $('[data-close-modal]', els.taskModal);
  if (modalBackdrop) modalBackdrop.addEventListener('click', () => closeTaskModal());
  els.taskForm.addEventListener('submit', handleTaskSubmit);
  els.taskTitleInput.addEventListener('input', () => {
    if (els.taskTitleInput.value.trim()) {
      els.titleField.classList.remove('has-error');
      els.titleError.textContent = '';
    }
  });

  els.board.addEventListener('click', (event) => {
    const addBtn = event.target.closest('[data-add]');
    if (addBtn) {
      const status = STATUSES.includes(addBtn.dataset.add) ? addBtn.dataset.add : 'todo';
      openTaskModal({ mode: 'create', status });
      return;
    }
    handleBoardClick(event);
  });
  els.board.addEventListener('pointerdown', (event) => {
    els.board.classList.remove('is-initial');
    handleBoardPointerDown(event);
  });
  els.board.addEventListener('keydown', handleBoardKeydown);

  els.focusJump.addEventListener('click', handleFocusJump);

  els.toastAction.addEventListener('click', () => {
    if (!toastActionHandler) return;
    const handler = toastActionHandler;
    hideToast();
    handler();
  });

  const brand = $('.brand');
  if (brand) {
    brand.addEventListener('click', (event) => {
      event.preventDefault();
      window.scrollTo({ top: 0, behavior: REDUCED_MOTION.matches ? 'auto' : 'smooth' });
    });
  }

  if (els.authBtn) els.authBtn.addEventListener('click', () => openAuthModal(authState.token ? 'account' : 'login'));
  if (els.authCloseBtn) els.authCloseBtn.addEventListener('click', () => closeAuthModal());
  if (els.authCancelBtn) els.authCancelBtn.addEventListener('click', () => closeAuthModal());
  const authBackdrop = els.authModal ? $('[data-close-auth]', els.authModal) : null;
  if (authBackdrop) authBackdrop.addEventListener('click', () => closeAuthModal());
  if (els.authForm) els.authForm.addEventListener('submit', handleAuthSubmit);
  if (els.authTabLogin) els.authTabLogin.addEventListener('click', () => setAuthMode('login'));
  if (els.authTabRegister) els.authTabRegister.addEventListener('click', () => setAuthMode('register'));
  if (els.authLogoutBtn) els.authLogoutBtn.addEventListener('click', handleLogout);
  if (els.newConversationBtn) {
    els.newConversationBtn.addEventListener('click', async () => {
      try {
        await createConversation('新对话');
      } catch (error) {
        showToast('新建会话失败，请检查后端服务');
      }
    });
  }
  if (els.deleteConversationBtn) {
    els.deleteConversationBtn.addEventListener('click', deleteCurrentConversation);
  }
  if (els.conversationSelect) {
    els.conversationSelect.addEventListener('change', (event) => {
      switchConversation(Number(event.target.value));
    });
  }
  [els.authUsernameInput, els.authPasswordInput, els.authDisplayNameInput].forEach((input) => {
    if (input) {
      input.addEventListener('input', () => {
        if (els.authError) els.authError.textContent = '';
      });
    }
  });

  els.openAiBtn.addEventListener('click', openDrawer);
  if (els.openAiTileBtn) els.openAiTileBtn.addEventListener('click', openDrawer);
  els.aiCloseBtn.addEventListener('click', () => closeDrawer());
  els.drawerBackdrop.addEventListener('click', () => closeDrawer());
  els.aiSettingsBtn.addEventListener('click', () => toggleSettings());
  els.aiSettingsApply.addEventListener('click', applySettings);
  els.aiSettingsReset.addEventListener('click', resetSettings);

  els.quickPrompts.addEventListener('click', (event) => {
    const btn = event.target.closest('[data-quick]');
    if (!btn || drawerState.busy) return;
    const action = QUICK_ACTIONS[btn.dataset.quick];
    if (!action) return;
    sendAiMessage(action.build(), { displayText: action.display });
  });

  els.aiInput.addEventListener('input', () => {
    autoGrowInput();
    updateComposeState();
  });
  els.aiInput.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      if (!drawerState.busy && els.aiInput.value.trim()) sendAiMessage(els.aiInput.value);
    }
  });
  els.aiSendBtn.addEventListener('click', handleSendClick);

  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') {
      if (authUi.open) {
        event.preventDefault();
        closeAuthModal();
        return;
      }
      if (modalState.open) {
        event.preventDefault();
        closeTaskModal();
        return;
      }
      if (drawerState.open) {
        if (!els.aiSettings.hidden) {
          event.preventDefault();
          toggleSettings(false);
          els.aiSettingsBtn.focus({ preventScroll: true });
          return;
        }
        event.preventDefault();
        closeDrawer();
        return;
      }
      if (els.toast.classList.contains('is-open')) hideToast();
      return;
    }
    if (event.key === 'Tab') {
      if (authUi.open) trapFocus($('.modal', els.authModal), event);
      else if (modalState.open) trapFocus($('.modal', els.taskModal), event);
      else if (drawerState.open) trapFocus(els.aiDrawer, event);
    }
  });

  window.addEventListener('storage', (event) => {
    if (event.key === AUTH_KEY) {
      authState = loadAuthState();
      resetConversationState();
      updateAuthUI();
      if (authUi.open) renderAuthModal();
      return;
    }
    if (event.key === GUEST_KEY) {
      guestState = loadGuestState();
      resetConversationState();
      return;
    }
    if (event.key !== STORAGE_KEY) return;
    tasks = loadTasks();
    renderAll({ instant: true });
  });
}

function init() {
  updateDates();
  buildSegments();
  els.taskModal.inert = true;
  if (els.authModal) els.authModal.inert = true;
  els.aiDrawer.inert = true;
  updateComposeState();
  bindEvents();
  updateAuthUI();

  renderBoard();
  updateHero();
  updateTagSuggestions();
  els.board.classList.add('is-initial');
  window.setTimeout(() => els.board.classList.remove('is-initial'), 1600);

  applyAiStatus('checking');
  probeNewAI(true);
  restoreSession();
  window.setInterval(() => {
    if (!document.hidden) probeNewAI(true);
  }, 30000);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) probeNewAI(true);
  });
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', init);
} else {
  init();
}
