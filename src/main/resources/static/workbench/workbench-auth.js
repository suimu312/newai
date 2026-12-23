/* ==========================================================================
   NewAI Workbench — 认证、游客会话、任务云同步与多会话模块
   依赖 workbench-core.js；UI 元素与全局状态在 app.js 运行时提供。
   ========================================================================== */

function loadAuthState() {
  const empty = { token: '', user: null, syncing: false, syncTimer: 0, syncErrorShown: false, offline: false };
  const raw = safeStorageGet(AUTH_KEY);
  if (!raw) return empty;
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed.token === 'string' && parsed.token
      && parsed.user && typeof parsed.user.username === 'string') {
      return { ...empty, token: parsed.token, user: parsed.user };
    }
  } catch (error) {
    /* 忽略损坏的登录态 */
  }
  return empty;
}

function loadGuestState() {
  const raw = safeStorageGet(GUEST_KEY);
  if (!raw) return { token: '', guestId: '' };
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed.token === 'string' && parsed.token) {
      return { token: parsed.token, guestId: typeof parsed.guestId === 'string' ? parsed.guestId : '' };
    }
  } catch (error) {
    /* 忽略损坏的游客状态 */
  }
  return { token: '', guestId: '' };
}

function persistGuestState() {
  if (guestState.token) safeStorageSet(GUEST_KEY, JSON.stringify(guestState));
  else safeStorageRemove(GUEST_KEY);
}

function clearGuestState() {
  guestState = { token: '', guestId: '' };
  persistGuestState();
}

let authState = loadAuthState();
let guestState = loadGuestState();
const authUi = { open: false, mode: 'login', returnFocus: null };
const conversationState = { list: [], currentId: null, loadedOwner: '' };
let taskSyncVersion = 0;

function persistAuthState() {
  if (authState.token && authState.user) {
    safeStorageSet(AUTH_KEY, JSON.stringify({ token: authState.token, user: authState.user }));
  } else {
    safeStorageRemove(AUTH_KEY);
  }
}

function parseServerTime(value) {
  if (Number.isFinite(value)) return value;
  if (typeof value === 'string' && value) {
    const ms = Date.parse(value);
    if (Number.isFinite(ms)) return ms;
  }
  return Date.now();
}

function fromServerTask(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const createdAt = parseServerTime(raw.createdAt);
  const completedAt = raw.completedAt ? parseServerTime(raw.completedAt) : null;
  return sanitizeTask({
    id: raw.id,
    title: raw.title,
    note: raw.note,
    tag: raw.tag,
    status: raw.status,
    priority: raw.priority,
    createdAt,
    completedAt: raw.status === 'done' ? (completedAt || createdAt) : null
  });
}

function toServerTask(task, index) {
  const createdAt = Number.isFinite(task.createdAt) ? task.createdAt : Date.now();
  const completedAt = task.status === 'done'
    ? (Number.isFinite(task.completedAt) ? task.completedAt : createdAt)
    : null;
  return {
    id: task.id,
    title: task.title,
    note: task.note,
    tag: task.tag,
    status: task.status,
    priority: task.priority,
    sortOrder: index,
    createdAt: new Date(createdAt).toISOString(),
    updatedAt: new Date().toISOString(),
    completedAt: completedAt ? new Date(completedAt).toISOString() : null
  };
}

function updateAuthUI() {
  const loggedIn = !!authState.token && !!authState.user;
  if (els.authBtnLabel) els.authBtnLabel.textContent = loggedIn ? authState.user.displayName : '登录同步';
  if (els.authBtn) {
    els.authBtn.title = loggedIn ? '已登录，点击查看账号与同步状态' : '登录后同步任务到云端';
    els.authBtn.dataset.state = loggedIn ? (authState.offline ? 'offline' : 'online') : 'guest';
  }
  if (els.authDot) els.authDot.dataset.state = loggedIn ? (authState.offline ? 'offline' : 'online') : 'guest';
  if (els.footerSync) {
    let text = '本地模式 · 数据保存在此浏览器';
    let state = 'guest';
    if (loggedIn) {
      if (authState.syncing) {
        text = '正在同步到云端…';
        state = 'online';
      } else if (authState.offline) {
        text = '离线保存 · 恢复连接后自动同步';
        state = 'offline';
      } else {
        text = `云端已同步 · ${authState.user.username}`;
        state = 'online';
      }
    }
    els.footerSync.textContent = text;
    els.footerSync.dataset.state = state;
  }
  updateEndpointHint();
}

async function getChatToken(forceRefresh = false) {
  if (authState.token) return authState.token;
  if (!forceRefresh && guestState.token) return guestState.token;
  const response = await fetch(`${aiConfig.apiBase}/api/auth/guest`, { method: 'POST', cache: 'no-store' });
  let data = null;
  try { data = await response.json(); } catch (error) { data = null; }
  if (!response.ok || !data || !data.token) {
    throw new Error((data && data.error) || '无法创建游客会话');
  }
  guestState = { token: data.token, guestId: data.guestId || '' };
  persistGuestState();
  return guestState.token;
}

/**
 * 聊天相关请求（会话 + AI）：登录用户带账号 JWT；游客自动获取服务端签发的 guestId JWT，并在过期时自动续签一次。
 */
async function chatApiFetch(path, options = {}) {
  let token = await getChatToken();
  const buildHeaders = (bearer) => {
    const headers = { ...(options.headers || {}), Authorization: `Bearer ${bearer}` };
    if (options.body && !headers['Content-Type']) headers['Content-Type'] = 'application/json';
    return headers;
  };
  let response = await fetch(`${aiConfig.apiBase}${path}`, {
    ...options,
    headers: buildHeaders(token),
    cache: 'no-store'
  });
  if (response.status === 401 && !authState.token) {
    clearGuestState();
    token = await getChatToken(true);
    response = await fetch(`${aiConfig.apiBase}${path}`, {
      ...options,
      headers: buildHeaders(token),
      cache: 'no-store'
    });
  }
  return response;
}

function currentOwnerKey() {
  return authState.token && authState.user
    ? `USER:${authState.user.id}`
    : `GUEST:${guestState.guestId || ''}`;
}

function loadStoredConversation() {
  const raw = safeStorageGet(CONVERSATION_KEY);
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed.id === 'number') return parsed;
  } catch (error) {
    /* noop */
  }
  return null;
}

function persistCurrentConversation() {
  if (!conversationState.currentId) return;
  safeStorageSet(CONVERSATION_KEY, JSON.stringify({
    owner: currentOwnerKey(),
    id: conversationState.currentId
  }));
}

function resetConversationState() {
  conversationState.list = [];
  conversationState.currentId = null;
  conversationState.loadedOwner = '';
  renderConversationSelect();
}

function renderConversationSelect() {
  if (!els.conversationSelect) return;
  els.conversationSelect.innerHTML = '';
  conversationState.list.forEach((conversation) => {
    const option = document.createElement('option');
    option.value = String(conversation.id);
    option.textContent = conversation.title || '新对话';
    option.selected = conversation.id === conversationState.currentId;
    els.conversationSelect.appendChild(option);
  });
  els.conversationSelect.disabled = conversationState.list.length === 0;
  if (els.deleteConversationBtn) els.deleteConversationBtn.disabled = !conversationState.currentId;
}

function resetConversationMessages() {
  if (drawerState.busy && drawerState.abortController) {
    drawerState.abortController.abort();
  }
  drawerState.busy = false;
  drawerState.abortController = null;
  Array.from(els.aiMessages.querySelectorAll('.ai-msg')).forEach((node) => node.remove());
  if (els.aiWelcome) els.aiWelcome.hidden = false;
  updateComposeState();
}

function renderHistoryAssistant(text) {
  const msg = appendAssistantMessage();
  msg.text = text;
  msg.status = 'done';
  ensureAssistantTextEl(msg);
  msg.textEl.innerHTML = renderMarkdown(text);
  return msg;
}

async function loadConversationHistory(id) {
  if (!id || drawerState.busy) return;
  const requestId = id;
  try {
    const response = await chatApiFetch(`/api/conversations/${id}/messages`);
    if (!response.ok) return;
    const list = await response.json();
    if (!Array.isArray(list) || !list.length) return;
    if (conversationState.currentId !== requestId || drawerState.busy) return;
    resetConversationMessages();
    list.forEach((item) => {
      if (!item || !item.text) return;
      if (item.role === 'user') {
        appendUserMessage(item.text);
      } else if (item.role === 'assistant') {
        renderHistoryAssistant(item.text);
      } else if (item.role === 'system' && item.text.startsWith('【历史对话摘要】')) {
        renderHistoryAssistant(item.text);
      }
    });
    scrollMessagesToBottom(true);
  } catch (error) {
    /* 历史加载失败不影响新对话 */
  }
}

async function loadConversations(options = {}) {
  try {
    const response = await chatApiFetch('/api/conversations');
    if (!response.ok) throw new Error('加载会话失败');
    const list = await response.json();
    conversationState.list = Array.isArray(list) ? list : [];
    conversationState.loadedOwner = currentOwnerKey();
    const stored = loadStoredConversation();
    const storedId = stored && stored.owner === currentOwnerKey() ? stored.id : null;
    if (conversationState.list.some((item) => item.id === storedId)) {
      conversationState.currentId = storedId;
    } else if (conversationState.list.length) {
      conversationState.currentId = conversationState.list[0].id;
    } else {
      conversationState.currentId = null;
    }
    if (!conversationState.currentId && options.createIfEmpty !== false) {
      await createConversation('新对话', { silent: true });
      return;
    }
    persistCurrentConversation();
    renderConversationSelect();
    if (conversationState.currentId && options.loadHistory !== false) {
      loadConversationHistory(conversationState.currentId);
    }
  } catch (error) {
    renderConversationSelect();
  }
}

async function createConversation(title = '新对话', options = {}) {
  const response = await chatApiFetch('/api/conversations', {
    method: 'POST',
    body: JSON.stringify({ title })
  });
  let data = null;
  try { data = await response.json(); } catch (error) { data = null; }
  if (!response.ok || !data || !data.id) {
    throw new Error((data && data.error) || '创建会话失败');
  }
  conversationState.loadedOwner = currentOwnerKey();
  conversationState.list = [data, ...conversationState.list.filter((item) => item.id !== data.id)];
  conversationState.currentId = data.id;
  persistCurrentConversation();
  renderConversationSelect();
  if (!options.silent) {
    resetConversationMessages();
    showToast('已新建会话', { duration: 1800 });
    els.aiInput.focus({ preventScroll: true });
  }
  return data;
}

function switchConversation(id) {
  if (!id || id === conversationState.currentId) return;
  if (!conversationState.list.some((item) => item.id === id)) return;
  conversationState.currentId = id;
  persistCurrentConversation();
  renderConversationSelect();
  resetConversationMessages();
  loadConversationHistory(id);
}

async function deleteCurrentConversation() {
  const id = conversationState.currentId;
  if (!id) return;
  try {
    const response = await chatApiFetch(`/api/conversations/${id}`, { method: 'DELETE' });
    if (!response.ok && response.status !== 404) throw new Error('删除会话失败');
    conversationState.list = conversationState.list.filter((item) => item.id !== id);
    conversationState.currentId = null;
    resetConversationMessages();
    if (conversationState.list.length) {
      conversationState.currentId = conversationState.list[0].id;
      persistCurrentConversation();
      renderConversationSelect();
    } else {
      await createConversation('新对话', { silent: true });
    }
    showToast('已删除会话', { duration: 1800 });
  } catch (error) {
    showToast('删除会话失败，请稍后重试');
  }
}

async function authRequest(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (authState.token) headers.Authorization = `Bearer ${authState.token}`;
  if (options.body && !headers['Content-Type']) headers['Content-Type'] = 'application/json';
  const response = await fetch(`${aiConfig.apiBase}${path}`, {
    ...options,
    headers,
    cache: 'no-store'
  });
  const text = await response.text();
  let data = null;
  if (text) {
    try { data = JSON.parse(text); } catch (error) { data = null; }
  }
  if (response.status === 401 && authState.token) handleSessionExpired();
  if (!response.ok) {
    const error = new Error((data && data.error) || `请求失败（${response.status}）`);
    error.status = response.status;
    throw error;
  }
  return data;
}

function handleSessionExpired() {
  window.clearTimeout(authState.syncTimer);
  authState = { token: '', user: null, syncing: false, syncTimer: 0, syncErrorShown: false, offline: false };
  taskSyncVersion = 0;
  persistAuthState();
  resetConversationState();
  updateAuthUI();
  if (authUi.open) renderAuthModal();
  showToast('登录已过期，请重新登录', { duration: 3200 });
}

function scheduleServerSync() {
  if (!authState.token || !authState.user) return;
  window.clearTimeout(authState.syncTimer);
  authState.syncTimer = window.setTimeout(() => {
    syncTasksToServer();
  }, 380);
}

async function syncTasksToServer(options = {}) {
  if (!authState.token) return false;
  if (authState.syncing) {
    scheduleServerSync();
    return false;
  }
  authState.syncing = true;
  updateAuthUI();
  try {
    const result = await authRequest('/api/tasks/sync', {
      method: 'PUT',
      body: JSON.stringify({ tasks: tasks.map(toServerTask), baseVersion: taskSyncVersion })
    });
    if (result && typeof result.version === 'number') {
      taskSyncVersion = result.version;
    }
    authState.syncing = false;
    authState.offline = false;
    authState.syncErrorShown = false;
    updateAuthUI();
    return true;
  } catch (error) {
    authState.syncing = false;
    if (authState.token && error.status === 409) {
      authState.offline = false;
      authState.syncErrorShown = false;
      updateAuthUI();
      await hydrateFromServer();
      if (!options.silent) showToast('任务已在其他设备更新，已刷新为最新内容');
      return false;
    }
    if (authState.token) {
      authState.offline = true;
      updateAuthUI();
      if (!options.silent && !authState.syncErrorShown) {
        authState.syncErrorShown = true;
        showToast('云端同步失败，修改已保存在本地');
      }
    }
    return false;
  }
}

async function hydrateFromServer() {
  if (!authState.token) return false;
  try {
    const me = await authRequest('/api/auth/me');
    if (!authState.token) return false;
    authState.user = me;
    persistAuthState();
    const snapshot = await authRequest('/api/tasks/snapshot');
    if (!authState.token) return false;
    const serverTasks = snapshot && Array.isArray(snapshot.tasks) ? snapshot.tasks : [];
    taskSyncVersion = snapshot && typeof snapshot.version === 'number' ? snapshot.version : 0;
    if (serverTasks.length) {
      tasks = serverTasks.map(fromServerTask).filter(Boolean);
      saveTasksToStorage(tasks);
    } else if (tasks.length) {
      const synced = await syncTasksToServer({ silent: true });
      if (!synced) return false;
    }
    authState.offline = false;
    authState.syncErrorShown = false;
    updateAuthUI();
    renderAll({ instant: true });
    return true;
  } catch (error) {
    if (authState.token) {
      authState.offline = true;
      updateAuthUI();
    }
    return false;
  }
}

async function restoreSession() {
  if (!authState.token) {
    updateAuthUI();
    return;
  }
  updateAuthUI();
  await hydrateFromServer();
}

function setAuthMode(mode) {
  authUi.mode = mode === 'register' ? 'register' : 'login';
  const isRegister = authUi.mode === 'register';
  if (els.authTabLogin) {
    els.authTabLogin.classList.toggle('is-active', !isRegister);
    els.authTabLogin.setAttribute('aria-selected', String(!isRegister));
  }
  if (els.authTabRegister) {
    els.authTabRegister.classList.toggle('is-active', isRegister);
    els.authTabRegister.setAttribute('aria-selected', String(isRegister));
  }
  if (els.authDisplayNameField) els.authDisplayNameField.hidden = !isRegister;
  if (els.authSubmitText) els.authSubmitText.textContent = isRegister ? '注册并登录' : '登录';
  if (els.authModalTitle) els.authModalTitle.textContent = isRegister ? '注册 newai 账号' : '登录同步工作台';
  if (els.authPasswordInput) els.authPasswordInput.autocomplete = isRegister ? 'new-password' : 'current-password';
  if (els.authError) els.authError.textContent = '';
}

function renderAuthModal() {
  const loggedIn = !!authState.token && !!authState.user;
  if (els.authTabs) els.authTabs.hidden = loggedIn;
  if (els.authForm) els.authForm.hidden = loggedIn;
  if (els.authAccountBox) els.authAccountBox.hidden = !loggedIn;
  if (els.authAccountActions) els.authAccountActions.hidden = !loggedIn;
  if (loggedIn) {
    if (els.authModalTitle) els.authModalTitle.textContent = '账号与同步';
    if (els.authAccountName) els.authAccountName.textContent = `${authState.user.displayName} (@${authState.user.username})`;
    if (els.authAccountMeta) {
      els.authAccountMeta.textContent = authState.offline
        ? '当前离线：修改先保存在本地，恢复连接后会自动同步到云端。'
        : '已连接云端：任务保存在 MySQL，AI 对话通过 JWT 鉴权并绑定当前账号。';
    }
  } else {
    setAuthMode(authUi.mode);
  }
}

function openAuthModal(mode = 'login') {
  if (drawerState.open) closeDrawer({ restoreFocus: false });
  if (modalState.open) closeTaskModal({ restoreFocus: false });
  authUi.returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
  authUi.open = true;
  if (!authState.token) authUi.mode = mode === 'register' ? 'register' : 'login';
  renderAuthModal();
  els.authModal.inert = false;
  els.authModal.classList.add('is-open');
  els.authModal.setAttribute('aria-hidden', 'false');
  document.body.classList.add('no-scroll');
  window.setTimeout(() => {
    if (!authUi.open) return;
    const target = authState.token ? els.authLogoutBtn : els.authUsernameInput;
    if (target) target.focus({ preventScroll: true });
  }, 80);
}

function closeAuthModal(options = {}) {
  if (!authUi.open) return;
  const restoreFocus = options.restoreFocus !== false;
  const returnFocus = authUi.returnFocus;
  authUi.open = false;
  els.authModal.classList.remove('is-open');
  els.authModal.setAttribute('aria-hidden', 'true');
  els.authModal.inert = true;
  if (!modalState.open && !drawerState.open) document.body.classList.remove('no-scroll');
  if (restoreFocus) {
    const target = returnFocus && returnFocus.isConnected ? returnFocus : els.authBtn;
    if (target) target.focus({ preventScroll: true });
  }
}

async function handleAuthSubmit(event) {
  event.preventDefault();
  const username = els.authUsernameInput.value.trim();
  const password = els.authPasswordInput.value;
  const displayName = els.authDisplayNameInput.value.trim();
  const isRegister = authUi.mode === 'register';
  els.authError.textContent = '';

  if (!/^[A-Za-z0-9_]{3,30}$/.test(username)) {
    els.authError.textContent = '用户名需为 3-30 位字母、数字或下划线';
    els.authUsernameInput.focus({ preventScroll: true });
    return;
  }
  if (password.length < 6 || password.length > 72) {
    els.authError.textContent = '密码长度需为 6-72 位';
    els.authPasswordInput.focus({ preventScroll: true });
    return;
  }
  if (displayName.length > 80) {
    els.authError.textContent = '昵称最多 80 个字符';
    return;
  }

  els.authSubmitBtn.disabled = true;
  els.authSubmitText.textContent = '处理中…';
  try {
    const endpoint = isRegister ? '/api/auth/register' : '/api/auth/login';
    const body = isRegister
      ? { username, password, displayName: displayName || undefined }
      : { username, password };
    const response = await fetch(`${aiConfig.apiBase}${endpoint}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      cache: 'no-store'
    });
    let data = null;
    try { data = await response.json(); } catch (error) { data = null; }
    if (!response.ok) {
      throw new Error((data && data.error) || `请求失败（${response.status}）`);
    }
    authState.token = data.token;
    authState.user = data.user;
    authState.offline = false;
    authState.syncErrorShown = false;
    persistAuthState();
    resetConversationState();
    updateAuthUI();
    const synced = await hydrateFromServer();
    closeAuthModal();
    showToast(synced
      ? `欢迎，${data.user.displayName} · 任务已同步到云端`
      : `欢迎，${data.user.displayName} · 当前离线，修改会先保存在本地`, { duration: 3200 });
  } catch (error) {
    const message = error && error.message && !/Failed to fetch|NetworkError|Load failed/i.test(error.message)
      ? error.message
      : '无法连接 newai 后端，请确认服务已启动（默认端口 8080）';
    els.authError.textContent = message;
  } finally {
    els.authSubmitBtn.disabled = false;
    els.authSubmitText.textContent = authUi.mode === 'register' ? '注册并登录' : '登录';
  }
}

function handleLogout() {
  window.clearTimeout(authState.syncTimer);
  authState = { token: '', user: null, syncing: false, syncTimer: 0, syncErrorShown: false, offline: false };
  taskSyncVersion = 0;
  persistAuthState();
  resetConversationState();
  updateAuthUI();
  renderAuthModal();
  closeAuthModal();
  showToast('已退出登录，任务仍保留在本地', { duration: 2600 });
}

const drawerState = {
  open: false,
  busy: false,
  online: false,
  probing: false,
  abortController: null
};

