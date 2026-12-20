import React, { useState, useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import { publicPaymentApi } from '@/api'
import { Card } from '@/components/ui/card'
import { QRCodeView } from '@/components/common/qr-code-view'
import { Clock, AlertCircle, Smartphone, WalletCards, ShieldCheck, ReceiptText } from 'lucide-react'

interface PaymentViewProps {
  publicToken: string
}

export const PaymentView: React.FC<PaymentViewProps> = ({ publicToken }) => {
  const [remaining, setRemaining] = useState<number | null>(null)
  const { data: order, isLoading, error } = useQuery({
    queryKey: ['payment-order', publicToken],
    queryFn: () => publicPaymentApi.getOrder(publicToken),
    enabled: !!publicToken,
  })
  const { data: checkData } = useQuery({
    queryKey: ['payment-check', publicToken],
    queryFn: () => publicPaymentApi.checkOrder(publicToken),
    enabled: !!publicToken && order?.state === 0,
    refetchInterval: (query) => (query.state.data?.state === 0 ? 2000 : false),
  })

  useEffect(() => {
    if (order?.remainingSeconds !== undefined) setRemaining(order.remainingSeconds)
  }, [order?.remainingSeconds])

  useEffect(() => {
    if (remaining === null || remaining <= 0) return
    const timer = setInterval(() => setRemaining((prev) => (prev && prev > 0 ? prev - 1 : 0)), 1000)
    return () => clearInterval(timer)
  }, [remaining])

  const currentState = checkData?.state ?? order?.state
  useEffect(() => {
    if (currentState === 1) window.location.hash = `#/payment/result/${publicToken}`
  }, [currentState, publicToken])

  if (isLoading) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-background p-4">
        <Card className="w-full max-w-sm p-8 text-center">
          <div className="mx-auto mb-4 size-8 animate-spin rounded-full border-[3px] border-primary border-t-transparent" />
          <div className="text-sm font-semibold text-[var(--slate-900)]">正在加载安全收银台</div>
          <div className="mt-2 text-[13px] text-muted-foreground">请稍候，正在核验订单信息</div>
        </Card>
      </div>
    )
  }

  if (error || !order) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-background p-4">
        <Card className="w-full max-w-md p-8 text-center">
          <div className="mx-auto mb-4 flex size-12 items-center justify-center rounded-xl bg-destructive/10 text-destructive"><AlertCircle className="size-6" /></div>
          <h1 className="text-lg font-bold text-[var(--slate-900)]">无法加载订单</h1>
          <p className="mt-2 text-[13px] leading-6 text-muted-foreground">该支付令牌不存在或已过期失效，请返回商户重新发起交易。</p>
        </Card>
      </div>
    )
  }

  const isWechat = order.payType === 1
  const isAlipay = order.payType === 2
  const payTypeName = isWechat ? '微信' : isAlipay ? '支付宝' : '在线'
  const minutes = Math.floor((remaining || 0) / 60)
  const seconds = (remaining || 0) % 60

  return (
    <div className="min-h-screen bg-background px-4 py-6 sm:px-6 sm:py-10">
      <div className="mx-auto max-w-[860px]">
        <div className="mb-6 flex items-center justify-center gap-2.5">
          <div className="flex size-9 items-center justify-center rounded-[10px] bg-gradient-to-br from-[#2563eb] to-[#06b6d4] text-white"><WalletCards className="size-5" /></div>
          <div>
            <div className="text-[17px] font-bold tracking-[-0.02em] text-[var(--slate-900)]">安全收银台</div>
            <div className="text-[9px] font-medium tracking-[0.14em] text-muted-foreground">SECURE CHECKOUT</div>
          </div>
        </div>

        <Card className="overflow-hidden p-0 shadow-[0_16px_50px_-20px_rgba(15,23,42,0.18)]">
          <div className="grid md:grid-cols-[0.95fr_1.05fr]">
            <div className="bg-[var(--surface-2)] p-6 sm:p-8 md:border-r md:border-border/60">
              <div className="flex items-center gap-2 text-[13px] font-medium text-muted-foreground"><ReceiptText className="size-4 text-primary" />本次应付金额</div>
              <div className="mt-4 text-[40px] font-bold leading-none tracking-[-0.04em] text-[var(--slate-900)]" data-numeric="true">
                <span className="mr-1 text-xl font-semibold text-primary">¥</span>{order.reallyPrice}
              </div>
              {order.isAuto === 1 ? (
                <div className="mt-4 rounded-lg border border-amber-500/20 bg-amber-500/[0.07] px-3 py-2.5 text-xs leading-5 text-amber-700">
                  扫码后如需手动输入金额，务必精确输入上方应付金额 <strong>{order.reallyPrice}</strong> 元；多付或少付均无法自动到账核销。
                </div>
              ) : order.price !== order.reallyPrice && (
                <div className="mt-4 rounded-lg border border-amber-500/20 bg-amber-500/[0.07] px-3 py-2.5 text-xs leading-5 text-amber-700">
                  为准确匹配到账，请务必支付实付金额 <strong>{order.reallyPrice}</strong> 元。
                </div>
              )}

              <div className="mt-7 space-y-3 border-t border-border/60 pt-5 text-[13px]">
                <div className="flex items-start justify-between gap-4">
                  <span className="shrink-0 text-muted-foreground">商户单号</span>
                  <span className="break-all text-right font-mono font-medium text-foreground">{order.payId}</span>
                </div>
                <div className="flex items-center justify-between gap-4">
                  <span className="text-muted-foreground">订单标价</span>
                  <span className="font-medium text-foreground" data-numeric="true">¥ {order.price}</span>
                </div>
                <div className="flex items-center justify-between gap-4">
                  <span className="text-muted-foreground">支付方式</span>
                  <span className="font-medium text-foreground">{payTypeName}支付</span>
                </div>
              </div>

              <div className="mt-7 flex items-start gap-2 text-xs leading-5 text-muted-foreground">
                <ShieldCheck className="mt-0.5 size-4 shrink-0 text-emerald-500" />
                <span>支付状态由服务端实时核验，请勿关闭页面或重复付款。</span>
              </div>
            </div>

            <div className="flex flex-col items-center justify-center p-6 text-center sm:p-8">
              <div className={`mb-3 flex size-11 items-center justify-center rounded-xl ${isWechat ? 'bg-emerald-500/10 text-emerald-600' : 'bg-blue-500/10 text-blue-600'}`}><Smartphone className="size-5" /></div>
              <h1 className="text-xl font-bold tracking-[-0.02em] text-[var(--slate-900)]">{payTypeName}扫码支付</h1>
              <p className="mt-2 text-[13px] text-muted-foreground">请使用{payTypeName} App 扫描下方二维码</p>

              <div className="my-6">
                {order.payUrl ? (
                  <QRCodeView url={order.payUrl} size={210} payType={order.payType} />
                ) : (
                  <div className="flex size-56 items-center justify-center rounded-xl border border-dashed border-border bg-[var(--surface-2)] px-6 text-[13px] text-muted-foreground">未获取到有效收款码</div>
                )}
              </div>

              <div className="inline-flex items-center gap-2 rounded-full border border-border/70 bg-[var(--surface-2)] px-3.5 py-2 text-[13px] text-muted-foreground">
                <Clock className="size-4 text-primary" />
                <span>{remaining === 0 ? '等待支付结果确认' : '支付剩余时间'}</span>
                {remaining !== 0 && (
                  <span className="font-mono font-bold tabular-nums text-foreground">{String(minutes).padStart(2, '0')}:{String(seconds).padStart(2, '0')}</span>
                )}
              </div>
            </div>
          </div>
        </Card>

        <div className="mt-5 text-center text-xs text-muted-foreground">安全收银台 · 订单信息加密传输</div>
      </div>
    </div>
  )
}
