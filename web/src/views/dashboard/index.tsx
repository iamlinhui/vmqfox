import React, { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { dashboardApi, monitorApi, orderApi } from '@/api'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { AnimatedNumber } from '@/components/common/animated-number'
import { StatusBadge } from '@/components/common/status-badge'
import { EmptyState } from '@/components/common/empty-state'
import { Button } from '@/components/ui/button'
import { Switch } from '@/components/ui/switch'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import {
  TrendingUp, CreditCard, CircleDollarSign, XCircle, RefreshCw, ReceiptText,
  CheckCircle2, Clock3, ArrowRight, Send, QrCode, Smartphone, Activity,
} from 'lucide-react'
import { toast } from 'sonner'
import dayjs from 'dayjs'

const formatHeartbeat = (value?: string) => {
  const timestamp = Number(value)
  if (!timestamp) return '暂无心跳'
  return dayjs(timestamp < 10000000000 ? timestamp * 1000 : timestamp).format('MM-DD HH:mm:ss')
}

export const DashboardView: React.FC = () => {
  const [autoRefresh, setAutoRefresh] = useState(true)
  const [countdown, setCountdown] = useState(8)
  const statsQuery = useQuery({ queryKey: ['dashboard-stats'], queryFn: dashboardApi.getStats })
  const recentOrdersQuery = useQuery({
    queryKey: ['dashboard-recent-orders'],
    queryFn: () => orderApi.list({ page: 1, limit: 6 }),
  })
  const monitorQuery = useQuery({ queryKey: ['monitor-status'], queryFn: monitorApi.get })

  const refetchAll = async () => {
    await Promise.all([statsQuery.refetch(), recentOrdersQuery.refetch(), monitorQuery.refetch()])
  }
  const handleRefresh = async () => {
    setCountdown(8)
    await refetchAll()
    toast.success('数据已刷新')
  }
  const isFetching = statsQuery.isFetching || recentOrdersQuery.isFetching || monitorQuery.isFetching

  React.useEffect(() => {
    if (!autoRefresh) {
      setCountdown(8)
      return
    }
    const timer = setInterval(() => {
      setCountdown((prev) => {
        if (prev <= 1) {
          refetchAll()
          return 8
        }
        return prev - 1
      })
    }, 1000)
    return () => clearInterval(timer)
  }, [autoRefresh, statsQuery.refetch, recentOrdersQuery.refetch, monitorQuery.refetch])

  const stats = statsQuery.data
  const todayOrder = stats?.todayOrder ?? 0
  const todaySuccessOrder = stats?.todaySuccessOrder ?? 0
  const todayCloseOrder = stats?.todayCloseOrder ?? 0
  const todayPendingOrder = Math.max(todayOrder - todaySuccessOrder - todayCloseOrder, 0)
  const successRate = todayOrder > 0 ? Math.round((todaySuccessOrder / todayOrder) * 100) : 0
  const recentOrders = recentOrdersQuery.data?.items ?? []

  const statCards = [
    {
      title: '今日收入', value: Number(stats?.todayMoney ?? 0), prefix: '¥ ', decimals: 2,
      icon: CircleDollarSign, color: 'text-emerald-600', bg: 'bg-emerald-500/10', trend: `成功订单 ${todaySuccessOrder} 笔`,
    },
    {
      title: '今日订单数', value: todayOrder, decimals: 0,
      icon: TrendingUp, color: 'text-primary', bg: 'bg-primary/10', trend: `支付成功率 ${successRate}%`,
    },
    {
      title: '今日关闭订单', value: todayCloseOrder, decimals: 0,
      icon: XCircle, color: 'text-amber-600', bg: 'bg-amber-500/10', trend: '超时未支付或人工关闭',
    },
    {
      title: '累计总收入', value: Number(stats?.countMoney ?? 0), prefix: '¥ ', decimals: 2,
      icon: CreditCard, color: 'text-sky-600', bg: 'bg-sky-500/10', trend: `历史总单 ${stats?.countOrder ?? 0} 笔`,
    },
  ]

  const monitorState = monitorQuery.data?.jkstate
  const monitorText = monitorState === '1' ? '运行正常' : monitorState === '0' ? '已掉线' : '未绑定或暂无心跳'
  const monitorTone = monitorState === '1' ? 'text-emerald-600' : monitorState === '0' ? 'text-red-600' : 'text-amber-600'
  const quickActions = [
    { label: '发起测试订单', hash: '#/test-order', icon: Send },
    { label: '管理微信码', hash: '#/qrcodes/wechat', icon: QrCode },
    { label: '管理支付宝码', hash: '#/qrcodes/alipay', icon: Smartphone },
    { label: '监控端配置', hash: '#/monitor', icon: Activity },
  ]

  return (
    <div className="page-stack">
      <Card className="flex flex-col gap-3 p-3 sm:flex-row sm:items-center sm:justify-between sm:px-4">
        <div className="flex items-center gap-3">
          <div className="section-icon !size-8"><RefreshCw className="size-4" /></div>
          <div className="text-sm font-semibold text-[var(--slate-900)]">经营概览</div>
        </div>
        <div className="flex items-center justify-between gap-4 sm:justify-end">
          <div className="flex items-center gap-2.5">
            <Switch checked={autoRefresh} onCheckedChange={setAutoRefresh} id="auto-refresh" />
            <label htmlFor="auto-refresh" className="cursor-pointer select-none text-[13px] font-medium">自动刷新</label>
            <span className="min-w-[54px] text-xs tabular-nums text-muted-foreground">{autoRefresh ? `${countdown}s` : '已暂停'}</span>
          </div>
          <Button variant="outline" size="sm" onClick={handleRefresh} disabled={isFetching}>
            <RefreshCw className={`size-3.5 ${isFetching ? 'animate-spin' : ''}`} />刷新
          </Button>
        </div>
      </Card>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {statCards.map((card, index) => {
          const Icon = card.icon
          return (
            <Card
              key={card.title}
              className="animate-fade-up p-4 hover:-translate-y-0.5 hover:shadow-[var(--shadow-panel-hover)]"
              style={{ '--delay': `${index * 60}ms` } as React.CSSProperties}
            >
              <div className="flex items-center gap-3.5">
                <div className={`flex size-12 shrink-0 items-center justify-center rounded-xl ${card.bg} ${card.color}`}>
                  <Icon className="size-5" strokeWidth={1.8} />
                </div>
                <div className="min-w-0">
                  <div className="text-[13px] font-medium text-muted-foreground">{card.title}</div>
                  <div className="mt-1.5 text-[26px] font-bold leading-none tracking-[-0.035em] text-[var(--slate-900)]" data-numeric="true">
                    <AnimatedNumber value={card.value} prefix={card.prefix} decimals={card.decimals} />
                  </div>
                </div>
              </div>
              <div className="mt-3.5 border-t border-border/55 pt-3 text-[13px] text-muted-foreground">{card.trend}</div>
            </Card>
          )
        })}
      </div>

      <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-[minmax(0,1fr)_320px]">
        <Card className="overflow-hidden p-0">
          <CardHeader className="flex-row items-center justify-between p-4">
            <div className="flex items-center gap-3">
              <div className="section-icon !size-8"><ReceiptText className="size-4" /></div>
              <CardTitle className="text-base">最近订单</CardTitle>
            </div>
            <Button variant="ghost" size="sm" onClick={() => { window.location.hash = '#/orders' }}>
              查看全部<ArrowRight className="size-3.5" />
            </Button>
          </CardHeader>
          <CardContent className="border-t border-border/60 p-0">
            {recentOrdersQuery.isLoading ? (
              <EmptyState icon={ReceiptText} title="正在加载订单" />
            ) : !recentOrders.length ? (
              <EmptyState icon={ReceiptText} title="暂无订单" description="发起测试订单后会显示在这里" />
            ) : (
              <>
                <Table wrapperClassName="hidden sm:block">
                  <TableHeader><TableRow>
                    <TableHead>商户单号</TableHead><TableHead>渠道</TableHead><TableHead>实付金额</TableHead><TableHead>状态</TableHead><TableHead>创建时间</TableHead>
                  </TableRow></TableHeader>
                  <TableBody>
                    {recentOrders.map((order) => (
                      <TableRow key={order.id}>
                        <TableCell><div className="max-w-56 truncate font-mono font-medium" title={order.pay_id}>{order.pay_id}</div></TableCell>
                        <TableCell>{order.type === 1 ? '微信' : '支付宝'}</TableCell>
                        <TableCell className="font-semibold text-primary" data-numeric="true">¥ {order.really_price}</TableCell>
                        <TableCell><StatusBadge state={order.state} stateText={order.state_text} /></TableCell>
                        <TableCell className="whitespace-nowrap font-mono text-[13px] text-muted-foreground">{order.create_time}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
                <div className="divide-y divide-border/60 sm:hidden">
                  {recentOrders.map((order) => (
                    <div key={order.id} className="p-4">
                      <div className="flex items-start justify-between gap-3">
                        <div className="min-w-0 break-all font-mono text-[13px] font-semibold">{order.pay_id}</div>
                        <StatusBadge state={order.state} stateText={order.state_text} />
                      </div>
                      <div className="mt-2 flex items-end justify-between gap-3">
                        <div className="text-xs text-muted-foreground">{order.type === 1 ? '微信' : '支付宝'} · {order.create_time}</div>
                        <div className="shrink-0 text-sm font-semibold text-primary">¥ {order.really_price}</div>
                      </div>
                    </div>
                  ))}
                </div>
              </>
            )}
          </CardContent>
        </Card>

        <div className="space-y-4">
          <Card>
            <CardHeader className="pb-4"><CardTitle className="text-base">今日订单状态</CardTitle></CardHeader>
            <CardContent>
              <div className="flex items-end justify-between">
                <span className="text-[13px] text-muted-foreground">支付成功率</span>
                <span className="text-2xl font-bold tracking-tight text-[var(--slate-900)]" data-numeric="true">{successRate}%</span>
              </div>
              <div
                className="mt-3 h-2 overflow-hidden rounded-full bg-slate-100"
                role="progressbar"
                aria-label="今日支付成功率"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={successRate}
              >
                <div className="h-full rounded-full bg-primary transition-[width] duration-300" style={{ width: `${successRate}%` }} />
              </div>
              <div className="mt-5 space-y-3 text-[13px]">
                <div className="flex items-center justify-between"><span className="flex items-center gap-2 text-muted-foreground"><CheckCircle2 className="size-4 text-emerald-600" />已支付</span><strong data-numeric="true">{todaySuccessOrder}</strong></div>
                <div className="flex items-center justify-between"><span className="flex items-center gap-2 text-muted-foreground"><Clock3 className="size-4 text-amber-500" />等待支付</span><strong data-numeric="true">{todayPendingOrder}</strong></div>
                <div className="flex items-center justify-between"><span className="flex items-center gap-2 text-muted-foreground"><XCircle className="size-4 text-slate-400" />已关闭</span><strong data-numeric="true">{todayCloseOrder}</strong></div>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader className="flex-row items-center justify-between pb-3">
              <CardTitle className="text-base">监控端状态</CardTitle>
              <span className={`status-dot text-[13px] font-medium ${monitorTone}`}>{monitorText}</span>
            </CardHeader>
            <CardContent>
              <div className="flex items-center justify-between text-[13px]">
                <span className="text-muted-foreground">最近心跳</span>
                <span className="font-mono text-foreground">{formatHeartbeat(monitorQuery.data?.lastheart)}</span>
              </div>
              <Button variant="outline" size="sm" className="mt-4 w-full" onClick={() => { window.location.hash = '#/monitor' }}>
                查看监控详情<ArrowRight className="size-3.5" />
              </Button>
            </CardContent>
          </Card>

          <Card>
            <CardHeader className="pb-3"><CardTitle className="text-base">快捷操作</CardTitle></CardHeader>
            <CardContent className="grid grid-cols-2 gap-2">
              {quickActions.map(({ label, hash, icon: Icon }) => (
                <button
                  key={hash}
                  type="button"
                  onClick={() => { window.location.hash = hash }}
                  className="flex min-h-20 flex-col items-start justify-between rounded-xl border border-border/70 bg-[var(--surface-2)] p-3 text-left text-[13px] font-medium transition-colors hover:border-primary/25 hover:bg-accent hover:text-primary"
                >
                  <Icon className="size-4 text-primary" />{label}
                </button>
              ))}
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  )
}
