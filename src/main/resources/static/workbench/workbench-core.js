/* ==========================================================================
   NewAI Workbench — 核心工具模块（存储 / 转义 / 本地键）
   ========================================================================== */

const AUTH_KEY = 'newai.workbench.auth.v1';
const GUEST_KEY = 'newai.workbench.guest.v1';
const CONVERSATION_KEY = 'newai.workbench.conversation.v1';

function escapeHtml(value) {
  return String(value == null ? '' : value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function safeStorageGet(key) {
  try {
    return window.localStorage.getItem(key);
  } catch (error) {
    return null;
  }
}

function safeStorageSet(key, value) {
  try {
    window.localStorage.setItem(key, value);
    return true;
  } catch (error) {
    return false;
  }
}

function safeStorageRemove(key) {
  try {
    window.localStorage.removeItem(key);
  } catch (error) {
    /* noop */
  }
}
