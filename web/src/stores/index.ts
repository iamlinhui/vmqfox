import { create } from 'zustand'

/**
 * 管理员会话状态。
 * access token 只写入 sessionStorage：关闭标签页即失效，
 * 不再像 localStorage 那样长期驻留在浏览器磁盘上被任意脚本读取。
 */
const TOKEN_KEY = 'vmq_token'
const USER_KEY = 'vmq_user'
const EXPIRES_KEY = 'vmq_exp'

function readSession(key: string): string | null {
  try {
    return sessionStorage.getItem(key)
  } catch {
    return null
  }
}

function writeSession(key: string, value: string): void {
  try {
    sessionStorage.setItem(key, value)
  } catch {
    // 禁用存储时仅依赖内存中的状态。
  }
}

function removeSession(key: string): void {
  try {
    sessionStorage.removeItem(key)
  } catch {
    // 禁用存储时无需额外处理。
  }
}

function purgeLegacyLocalToken(): void {
  try {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    localStorage.removeItem(EXPIRES_KEY)
  } catch {
    // 存储不可用时保持内存态。
  }
}

purgeLegacyLocalToken()

interface AuthState {
  token: string | null
  username: string | null
  expiresAt: number | null
  setAuth: (token: string, username: string, expiresAt: number) => void
  clearAuth: () => void
  isAuthenticated: () => boolean
}

export const useAuthStore = create<AuthState>((set, get) => ({
  token: readSession(TOKEN_KEY),
  username: readSession(USER_KEY),
  expiresAt: Number(readSession(EXPIRES_KEY)) || null,

  setAuth: (token, username, expiresAt) => {
    writeSession(TOKEN_KEY, token)
    writeSession(USER_KEY, username)
    writeSession(EXPIRES_KEY, String(expiresAt))
    set({ token, username, expiresAt })
  },

  clearAuth: () => {
    removeSession(TOKEN_KEY)
    removeSession(USER_KEY)
    removeSession(EXPIRES_KEY)
    set({ token: null, username: null, expiresAt: null })
  },

  isAuthenticated: () => {
    const { token, expiresAt } = get()
    if (!token) return false
    if (expiresAt && Date.now() / 1000 > expiresAt) {
      get().clearAuth()
      return false
    }
    return true
  },
}))
