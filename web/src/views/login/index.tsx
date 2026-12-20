import React, { useState } from 'react'
import { authApi } from '@/api'
import { useAuthStore } from '@/stores'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { User, Lock, ArrowRight, WalletCards } from 'lucide-react'
import { toast } from 'sonner'

export const LoginView: React.FC = () => {
  const { setAuth } = useAuthStore()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!username || !password) {
      toast.error('请输入用户名和密码')
      return
    }
    setLoading(true)
    try {
      const res = await authApi.login({ username, password })
      setAuth(res.accessToken, res.username, res.expiresAt)
      toast.success('登录成功')
      window.location.hash = '#/dashboard'
    } catch (err) {
      toast.error(err instanceof Error ? err.message : '登录失败，请检查账号密码')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="login-surface relative flex min-h-screen items-center justify-center overflow-hidden bg-[#f3f5fb] px-4 py-10">
      <div className="pointer-events-none absolute -left-28 -top-28 size-80 rounded-[64px] border border-blue-200/50 bg-blue-100/30 rotate-12" />
      <div className="pointer-events-none absolute -bottom-36 -right-24 size-96 rounded-full border border-cyan-200/50 bg-cyan-100/30" />
      <div className="pointer-events-none absolute right-[12%] top-[14%] size-3 rounded-full bg-blue-400/40" />
      <div className="pointer-events-none absolute bottom-[18%] left-[14%] size-2 rounded-full bg-cyan-500/40" />

      <main className="relative z-10 w-full max-w-[420px] animate-fade-up">
        <div className="mb-6 flex items-center justify-center gap-3">
          <div className="flex size-10 items-center justify-center rounded-xl bg-gradient-to-br from-[#2563eb] to-[#06b6d4] text-white shadow-[0_8px_20px_-8px_rgba(37,99,235,0.7)]">
            <WalletCards className="size-5" />
          </div>
          <div>
            <div className="text-lg font-bold tracking-[-0.025em] text-slate-900">收款管理</div>
            <div className="text-[9px] font-medium tracking-[0.16em] text-slate-500">PAYMENT CONSOLE</div>
          </div>
        </div>

        <section className="overflow-hidden rounded-[20px] border border-slate-200/70 bg-white shadow-[0_20px_60px_-20px_rgba(15,23,42,0.18)]">
          <div className="h-1 bg-gradient-to-r from-[#2563eb] via-[#3b82f6] to-[#06b6d4]" />
          <div className="p-7 sm:p-8">
            <div className="mb-7">
              <h1 className="text-[26px] font-bold tracking-[-0.03em] text-slate-900">登录控制台</h1>
              <p className="mt-1.5 text-sm text-slate-500">请输入管理员账号和密码</p>
            </div>

            <form onSubmit={handleLogin} className="space-y-5">
              <div className="space-y-2">
                <label htmlFor="login-username" className="text-sm font-medium text-slate-700">管理员账号</label>
                <div className="relative">
                  <User className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
                  <Input
                    id="login-username"
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    placeholder="请输入管理员账号"
                    autoComplete="username"
                    className="h-[46px] border-slate-200 bg-white pl-10 text-slate-900 placeholder:text-slate-400"
                    required
                    autoFocus
                  />
                </div>
              </div>

              <div className="space-y-2">
                <label htmlFor="login-password" className="text-sm font-medium text-slate-700">管理员密码</label>
                <div className="relative">
                  <Lock className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
                  <Input
                    id="login-password"
                    type="password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="请输入管理员密码"
                    autoComplete="current-password"
                    className="h-[46px] border-slate-200 bg-white pl-10 text-slate-900 placeholder:text-slate-400"
                    required
                  />
                </div>
              </div>

              <Button type="submit" disabled={loading} className="mt-2 h-[46px] w-full gap-2 rounded-lg text-sm">
                <span>{loading ? '正在登录...' : '登录'}</span>
                {!loading && <ArrowRight className="size-4" />}
              </Button>
            </form>
          </div>
        </section>
      </main>
    </div>
  )
}
