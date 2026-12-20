import React, { useEffect, useRef, useState } from 'react'
import {
  LayoutDashboard,
  ReceiptText,
  QrCode,
  Smartphone,
  Activity,
  Settings,
  Send,
  BookOpen,
  LogOut,
  Menu,
  X,
  ChevronDown,
  PanelLeftClose,
  PanelLeftOpen,
  WalletCards,
} from 'lucide-react'
import { useAuthStore } from '@/stores'
import { authApi } from '@/api'
import { toast } from 'sonner'
import { cn } from '@/lib/utils'

export type NavItem =
  | 'dashboard'
  | 'orders'
  | 'wechat-qrcodes'
  | 'alipay-qrcodes'
  | 'monitor'
  | 'settings'
  | 'test-order'
  | 'api-doc'

interface AppShellProps {
  currentTab: NavItem
  onTabChange: (tab: NavItem) => void
  children: React.ReactNode
}

const navGroups: {
  label: string
  items: { id: NavItem; label: string; icon: React.ComponentType<{ className?: string }> }[]
}[] = [
  {
    label: '工作台',
    items: [{ id: 'dashboard', label: '总览看板', icon: LayoutDashboard }],
  },
  {
    label: '收款管理',
    items: [
      { id: 'orders', label: '订单管理', icon: ReceiptText },
      { id: 'wechat-qrcodes', label: '微信码库', icon: QrCode },
      { id: 'alipay-qrcodes', label: '支付宝码库', icon: Smartphone },
      { id: 'monitor', label: '监控端状态', icon: Activity },
      { id: 'settings', label: '系统设置', icon: Settings },
    ],
  },
  {
    label: '开发工具',
    items: [
      { id: 'test-order', label: '发起测试', icon: Send },
      { id: 'api-doc', label: '开发文档', icon: BookOpen },
    ],
  },
]

const allNavItems = navGroups.flatMap((group) => group.items)

interface SidebarContentProps {
  currentTab: NavItem
  collapsed?: boolean
  mobile?: boolean
  onNavigate: (tab: NavItem) => void
  onCollapse?: () => void
  onClose?: () => void
}

const SidebarContent: React.FC<SidebarContentProps> = ({
  currentTab,
  collapsed = false,
  mobile = false,
  onNavigate,
  onCollapse,
  onClose,
}) => (
  <div className="flex h-full flex-col bg-gradient-to-b from-sidebar to-[var(--surface-2)]">
    <div className={cn('flex h-14 shrink-0 items-center border-b border-sidebar-border/70', collapsed ? 'justify-center px-2' : 'px-4')}>
      <div className="flex min-w-0 items-center gap-3">
        <div className="flex size-9 shrink-0 items-center justify-center rounded-[10px] bg-gradient-to-br from-[#2563eb] to-[#06b6d4] text-white shadow-[0_6px_16px_-6px_rgba(37,99,235,0.65)]">
          <WalletCards className="size-5" />
        </div>
        {!collapsed && (
          <div className="min-w-0">
            <div className="text-[17px] font-bold tracking-[-0.02em] text-[var(--slate-900)]">收款管理</div>
            <div className="mt-0.5 text-[10px] font-medium tracking-[0.12em] text-muted-foreground">PAYMENT CONSOLE</div>
          </div>
        )}
      </div>
      {mobile && (
        <button
          type="button"
          onClick={onClose}
          className="ml-auto flex size-9 items-center justify-center rounded-lg text-muted-foreground hover:bg-accent hover:text-primary"
          aria-label="关闭导航"
        >
          <X className="size-5" />
        </button>
      )}
    </div>

    <nav className={cn('flex-1 overflow-y-auto py-4', collapsed ? 'px-2' : 'px-3')} aria-label="主导航">
      {navGroups.map((group, groupIndex) => (
        <div key={group.label} className={cn(groupIndex > 0 && 'mt-4')}>
          {collapsed ? (
            <div className="mx-auto mb-2 h-px w-6 bg-sidebar-border" />
          ) : (
            <div className="mb-2 px-3 text-[11px] font-medium tracking-[0.08em] text-muted-foreground/80">
              {group.label}
            </div>
          )}
          <div className="space-y-1">
            {group.items.map((item) => {
              const Icon = item.icon
              const isActive = currentTab === item.id
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => onNavigate(item.id)}
                  title={collapsed ? item.label : undefined}
                  aria-current={isActive ? 'page' : undefined}
                  className={cn(
                    'group relative flex h-10 w-full items-center rounded-lg text-sm font-medium outline-none transition-colors focus-visible:ring-2 focus-visible:ring-primary/25',
                    collapsed ? 'justify-center px-0' : 'gap-3 px-3',
                    isActive
                      ? 'bg-sidebar-accent text-sidebar-accent-foreground'
                      : 'text-sidebar-foreground hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground'
                  )}
                >
                  {isActive && !collapsed && <span className="absolute left-0 h-4 w-0.5 rounded-full bg-primary" />}
                  <Icon className={cn('size-[18px] shrink-0 transition-transform group-hover:scale-105', isActive && 'text-primary')} />
                  {!collapsed && <span>{item.label}</span>}
                </button>
              )
            })}
          </div>
        </div>
      ))}
    </nav>

    <div className={cn('shrink-0 border-t border-sidebar-border/70 p-3', collapsed && 'px-2')}>
      {!mobile && (
        <button
          type="button"
          onClick={onCollapse}
          className={cn(
            'flex h-9 w-full items-center rounded-lg text-xs text-muted-foreground transition-colors hover:bg-sidebar-accent hover:text-primary',
            collapsed ? 'justify-center' : 'gap-2 px-3'
          )}
          title={collapsed ? '展开侧栏' : '收起侧栏'}
          aria-label={collapsed ? '展开侧栏' : '收起侧栏'}
        >
          {collapsed ? <PanelLeftOpen className="size-4" /> : <PanelLeftClose className="size-4" />}
          {!collapsed && <span>收起侧栏</span>}
        </button>
      )}
    </div>
  </div>
)

export const AppShell: React.FC<AppShellProps> = ({ currentTab, onTabChange, children }) => {
  const { username, clearAuth } = useAuthStore()
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [userMenuOpen, setUserMenuOpen] = useState(false)
  const userMenuRef = useRef<HTMLDivElement>(null)

  const currentNav = allNavItems.find((item) => item.id === currentTab)

  useEffect(() => {
    const handlePointerDown = (event: MouseEvent) => {
      if (userMenuRef.current && !userMenuRef.current.contains(event.target as Node)) {
        setUserMenuOpen(false)
      }
    }
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setUserMenuOpen(false)
        setMobileOpen(false)
      }
    }
    document.addEventListener('mousedown', handlePointerDown)
    document.addEventListener('keydown', handleKeyDown)
    return () => {
      document.removeEventListener('mousedown', handlePointerDown)
      document.removeEventListener('keydown', handleKeyDown)
    }
  }, [])

  const handleNavigate = (tab: NavItem) => {
    onTabChange(tab)
    setMobileOpen(false)
  }

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } catch {
      // 服务端登出失败不阻塞本地会话清理。
    }
    clearAuth()
    toast.success('已退出登录')
  }

  return (
    <div className="min-h-screen bg-background text-foreground">
      <aside
        className={cn(
          'fixed inset-y-0 left-0 z-40 hidden border-r border-sidebar-border/80 transition-[width] duration-200 md:block',
          collapsed ? 'w-16' : 'w-[220px]'
        )}
      >
        <SidebarContent
          currentTab={currentTab}
          collapsed={collapsed}
          onNavigate={handleNavigate}
          onCollapse={() => setCollapsed((value) => !value)}
        />
      </aside>

      {mobileOpen && (
        <div className="fixed inset-0 z-50 md:hidden">
          <button
            type="button"
            className="absolute inset-0 bg-slate-950/35 backdrop-blur-[2px]"
            onClick={() => setMobileOpen(false)}
            aria-label="关闭导航遮罩"
          />
          <aside className="absolute inset-y-0 left-0 w-[248px] animate-in slide-in-from-left shadow-2xl duration-200">
            <SidebarContent
              currentTab={currentTab}
              mobile
              onNavigate={handleNavigate}
              onClose={() => setMobileOpen(false)}
            />
          </aside>
        </div>
      )}

      <div className={cn('min-h-screen transition-[margin] duration-200', collapsed ? 'md:ml-16' : 'md:ml-[220px]')}>
        <header className="sticky top-0 z-30 flex h-14 items-center border-b border-border/70 bg-card/95 px-3 backdrop-blur-md sm:px-4">
          <button
            type="button"
            onClick={() => setMobileOpen(true)}
            className="mr-3 flex size-9 items-center justify-center rounded-lg text-muted-foreground hover:bg-accent hover:text-primary md:hidden"
            aria-label="打开导航"
          >
            <Menu className="size-5" />
          </button>

          <div className="min-w-0">
            <h1 className="truncate text-lg font-bold tracking-[-0.01em] text-[var(--slate-900)]">
              {currentNav?.label || '控制台'}
            </h1>
          </div>

          <div className="ml-auto flex items-center gap-2 sm:gap-3">
            <div className="relative" ref={userMenuRef}>
              <button
                type="button"
                onClick={() => setUserMenuOpen((value) => !value)}
                className="flex items-center gap-2.5 rounded-lg border border-transparent p-1.5 pr-2 transition-colors hover:border-border hover:bg-[var(--surface-2)]"
                aria-expanded={userMenuOpen}
                aria-haspopup="menu"
              >
                <span className="flex size-8 items-center justify-center rounded-lg bg-primary/10 text-sm font-bold text-primary">
                  {(username || 'A').slice(0, 1).toUpperCase()}
                </span>
                <span className="hidden text-left sm:block">
                  <span className="block max-w-28 truncate text-[13px] font-semibold text-foreground">{username || '管理员'}</span>
                  <span className="mt-0.5 block text-[10px] text-muted-foreground">系统管理员</span>
                </span>
                <ChevronDown className={cn('hidden size-3.5 text-muted-foreground transition-transform sm:block', userMenuOpen && 'rotate-180')} />
              </button>

              {userMenuOpen && (
                <div className="absolute right-0 top-[calc(100%+8px)] w-48 rounded-xl border border-border/70 bg-popover p-1.5 text-popover-foreground shadow-[0_12px_36px_-10px_rgba(15,23,42,0.22)]" role="menu">
                  <div className="border-b border-border/60 px-3 py-2.5 sm:hidden">
                    <div className="truncate text-sm font-semibold">{username || '管理员'}</div>
                    <div className="mt-0.5 text-xs text-muted-foreground">系统管理员</div>
                  </div>
                  <button
                    type="button"
                    onClick={handleLogout}
                    className="mt-1 flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-destructive transition-colors hover:bg-destructive/10"
                    role="menuitem"
                  >
                    <LogOut className="size-4" />
                    退出登录
                  </button>
                </div>
              )}
            </div>
          </div>
        </header>

        <main className="w-full p-3 sm:p-4">
          {children}
        </main>
      </div>
    </div>
  )
}
