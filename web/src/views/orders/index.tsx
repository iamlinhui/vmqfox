import React, { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { orderApi } from '@/api'
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Table, TableHeader, TableBody, TableHead, TableRow, TableCell } from '@/components/ui/table'
import { StatusBadge } from '@/components/common/status-badge'
import { CopyButton } from '@/components/common/copy-button'
import { EmptyState } from '@/components/common/empty-state'
import {
  ReceiptText,
  RotateCcw,
  Trash2,
  AlertTriangle,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react'
import { toast } from 'sonner'

function getPriceAdjustment(price: string, reallyPrice: string) {
  const cents = Math.round(Number(reallyPrice) * 100) - Math.round(Number(price) * 100)
  if (!Number.isFinite(cents) || cents === 0) return null
  return {
    text: `${cents > 0 ? '+' : '-'}${(Math.abs(cents) / 100).toFixed(2)}`,
    direction: cents > 0 ? '递增' : '递减',
  }
}

const OrderAmount: React.FC<{ price: string; reallyPrice: string }> = ({ price, reallyPrice }) => {
  const adjustment = getPriceAdjustment(price, reallyPrice)
  return (
    <div className="flex flex-col gap-1" data-numeric="true">
      <div className="flex items-center gap-2">
        <span className="text-sm font-semibold text-primary">实付 ¥ {reallyPrice}</span>
        {adjustment && (
          <span className="rounded-md bg-amber-500/10 px-1.5 py-0.5 text-xs font-medium text-amber-700">
            {adjustment.text}
          </span>
        )}
      </div>
      <span className="text-xs text-muted-foreground">
        {adjustment ? `标价 ¥ ${price} · ${adjustment.direction}区分` : '与订单标价一致'}
      </span>
    </div>
  )
}

const MobilePriceAdjustment: React.FC<{ price: string; reallyPrice: string }> = ({ price, reallyPrice }) => {
  const adjustment = getPriceAdjustment(price, reallyPrice)
  if (!adjustment) return null
  return (
    <div className="m-card-row">
      <span>金额调整</span>
      <span className="text-amber-700" data-numeric="true">{adjustment.direction} {adjustment.text} 元</span>
    </div>
  )
}

export const OrdersView: React.FC = () => {
  const queryClient = useQueryClient()
  const [page, setPage] = useState(1)
  const [limit] = useState(10)
  const [stateFilter, setStateFilter] = useState<number | undefined>(undefined)

  const { data, isLoading } = useQuery({
    queryKey: ['orders-list', page, limit, stateFilter],
    queryFn: () => orderApi.list({ page, limit, state: stateFilter }),
  })

  const reissueMutation = useMutation({
    mutationFn: (id: number) => orderApi.reissue(id),
    onSuccess: () => {
      toast.success('补单通知已成功触发')
      queryClient.invalidateQueries({ queryKey: ['orders-list'] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '补单失败'),
  })

  const deleteMutation = useMutation({
    mutationFn: (id: number) => orderApi.delete(id),
    onSuccess: () => {
      toast.success('订单已删除')
      queryClient.invalidateQueries({ queryKey: ['orders-list'] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '删除失败'),
  })

  const closeExpiredMutation = useMutation({
    mutationFn: () => orderApi.closeExpired(),
    onSuccess: (res) => {
      toast.success(`已关闭 ${res?.count ?? 0} 笔超时未支付订单`)
      queryClient.invalidateQueries({ queryKey: ['orders-list'] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '关闭超时订单失败'),
  })

  const deleteExpiredMutation = useMutation({
    mutationFn: () => orderApi.deleteExpired(),
    onSuccess: (res) => {
      toast.success(`已删除 ${res?.count ?? 0} 笔过期/关闭订单`)
      queryClient.invalidateQueries({ queryKey: ['orders-list'] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '清理过期订单失败'),
  })

  const totalPages = Math.ceil((data?.total || 0) / limit) || 1
  const filters = [
    { label: '全部状态', value: undefined },
    { label: '等待支付', value: 0 },
    { label: '已支付', value: 1 },
    { label: '通知失败', value: 2 },
    { label: '已关闭', value: -1 },
  ]

  return (
    <div className="page-stack">
      <Card className="overflow-hidden p-0">
        <CardHeader className="flex-col gap-4 space-y-0 p-5 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-center gap-3">
            <div className="section-icon"><ReceiptText className="size-[18px]" /></div>
            <div>
              <CardTitle>订单列表</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">共 {data?.total ?? 0} 笔交易记录</p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              onClick={() => closeExpiredMutation.mutate()}
              disabled={closeExpiredMutation.isPending}
            >
              <AlertTriangle className="size-3.5 text-amber-500" />关闭超时
            </Button>
            <Button
              variant="outline"
              size="sm"
              onClick={() => deleteExpiredMutation.mutate()}
              disabled={deleteExpiredMutation.isPending}
              className="text-destructive hover:border-destructive/20 hover:bg-destructive/10 hover:text-destructive"
            >
              <Trash2 className="size-3.5" />清理过期
            </Button>
          </div>
        </CardHeader>

        <div className="flex flex-wrap items-center gap-1 border-y border-border/60 bg-[var(--surface-2)] px-4 py-3">
          {filters.map((item) => (
            <button
              key={String(item.value)}
              type="button"
              onClick={() => {
                setStateFilter(item.value)
                setPage(1)
              }}
              className={`rounded-lg px-3 py-2 text-[13px] font-medium transition-colors ${
                stateFilter === item.value
                  ? 'bg-card text-primary shadow-sm ring-1 ring-border/70'
                  : 'text-muted-foreground hover:bg-card/70 hover:text-foreground'
              }`}
            >
              {item.label}
            </button>
          ))}
        </div>

        <CardContent className="p-4 sm:p-5">
          {isLoading ? (
            <EmptyState icon={ReceiptText} title="正在加载订单" description="请稍候，正在同步最新交易记录" />
          ) : !data?.items?.length ? (
            <EmptyState icon={ReceiptText} title="暂无匹配的订单" description="调整状态筛选，或发起一笔测试订单后再来看看" />
          ) : (
            <>
              <Table wrapperClassName="hidden md:block">
                <TableHeader>
                  <TableRow>
                    <TableHead>商户单号 / 系统单号</TableHead>
                    <TableHead>支付渠道</TableHead>
                    <TableHead>实付金额 / 调整</TableHead>
                    <TableHead>状态</TableHead>
                    <TableHead>创建时间</TableHead>
                    <TableHead className="text-right">操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {data.items.map((row) => (
                    <TableRow key={row.id}>
                      <TableCell>
                        <div className="flex min-w-44 flex-col gap-1">
                          <div className="flex items-center gap-1 font-mono text-sm font-semibold text-foreground">
                            <span>{row.pay_id}</span><CopyButton text={row.pay_id} label="商户单号" />
                          </div>
                          <span className="font-mono text-sm text-muted-foreground">{row.order_id}</span>
                        </div>
                      </TableCell>
                      <TableCell>
                        <span className={`inline-flex rounded-full px-2.5 py-1 text-xs font-medium ${
                          row.type === 1 ? 'bg-emerald-500/10 text-emerald-600' : 'bg-blue-500/10 text-blue-600'
                        }`}>
                          {row.type === 1 ? '微信支付' : '支付宝'}
                        </span>
                      </TableCell>
                      <TableCell><OrderAmount price={row.price} reallyPrice={row.really_price} /></TableCell>
                      <TableCell><StatusBadge state={row.state} stateText={row.state_text} /></TableCell>
                      <TableCell className="whitespace-nowrap font-mono text-sm text-foreground">{row.create_time}</TableCell>
                      <TableCell className="text-right">
                        <div className="flex items-center justify-end gap-1">
                          {row.state !== 1 && (
                            <Button
                              variant="ghost"
                              size="sm"
                              onClick={() => reissueMutation.mutate(row.id)}
                              disabled={reissueMutation.isPending}
                              className="text-primary"
                            >
                              <RotateCcw className="size-3.5" />补单
                            </Button>
                          )}
                          <Button
                            variant="ghost"
                            size="sm"
                            onClick={() => deleteMutation.mutate(row.id)}
                            disabled={deleteMutation.isPending}
                            className="text-destructive hover:bg-destructive/10 hover:text-destructive"
                            aria-label={`删除订单 ${row.pay_id}`}
                          >
                            <Trash2 className="size-3.5" />
                          </Button>
                        </div>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>

              <div className="m-cards md:hidden">
                {data.items.map((row) => (
                  <article className="m-card" key={row.id}>
                    <div className="m-card-top">
                      <div className="m-card-title font-mono">{row.pay_id}</div>
                      <StatusBadge state={row.state} stateText={row.state_text} />
                    </div>
                    <div className="m-card-meta">
                      <div className="m-card-row"><span>系统单号</span><span className="font-mono">{row.order_id}</span></div>
                      <div className="m-card-row"><span>支付渠道</span><span>{row.type === 1 ? '微信支付' : '支付宝'}</span></div>
                      <div className="m-card-row"><span>实付金额</span><span className="text-primary" data-numeric="true">¥ {row.really_price}</span></div>
                      <div className="m-card-row"><span>订单标价</span><span data-numeric="true">¥ {row.price}</span></div>
                      <MobilePriceAdjustment price={row.price} reallyPrice={row.really_price} />
                      <div className="m-card-row"><span>创建时间</span><span className="font-mono">{row.create_time}</span></div>
                    </div>
                    <div className="m-card-actions">
                      <CopyButton text={row.pay_id} label="商户单号" />
                      {row.state !== 1 && (
                        <Button variant="ghost" size="sm" onClick={() => reissueMutation.mutate(row.id)} disabled={reissueMutation.isPending}>
                          <RotateCcw className="size-3.5" />补单
                        </Button>
                      )}
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => deleteMutation.mutate(row.id)}
                        disabled={deleteMutation.isPending}
                        className="ml-auto text-destructive hover:bg-destructive/10 hover:text-destructive"
                      >
                        <Trash2 className="size-3.5" />删除
                      </Button>
                    </div>
                  </article>
                ))}
              </div>
            </>
          )}

          <div className="mt-4 flex items-center justify-between border-t border-border/55 pt-4">
            <span className="text-[13px] text-muted-foreground">第 {page} / {totalPages} 页</span>
            <div className="flex items-center gap-2">
              <Button variant="outline" size="sm" onClick={() => setPage((p) => Math.max(1, p - 1))} disabled={page <= 1} aria-label="上一页">
                <ChevronLeft className="size-4" /><span className="hidden sm:inline">上一页</span>
              </Button>
              <Button variant="outline" size="sm" onClick={() => setPage((p) => Math.min(totalPages, p + 1))} disabled={page >= totalPages} aria-label="下一页">
                <span className="hidden sm:inline">下一页</span><ChevronRight className="size-4" />
              </Button>
            </div>
          </div>
        </CardContent>
      </Card>
    </div>
  )
}
