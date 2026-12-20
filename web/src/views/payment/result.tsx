import React, { useState, useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import { publicPaymentApi } from '@/api'
import { Card, CardContent } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { CheckCircle2, ArrowRight, WalletCards, ShieldCheck } from 'lucide-react'

interface PaymentResultViewProps {
  publicToken: string
}

function safeExternalUrl(raw: string | undefined): string | null {
  if (!raw) return null
  try {
    const parsed = new URL(raw, window.location.origin)
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return null
    return parsed.toString()
  } catch {
    return null
  }
}

export const PaymentResultView: React.FC<PaymentResultViewProps> = ({ publicToken }) => {
  const [countdown, setCountdown] = useState(5)
  const { data: order } = useQuery({
    queryKey: ['payment-result-order', publicToken],
    queryFn: () => publicPaymentApi.getOrder(publicToken),
    enabled: !!publicToken,
  })
  const { data: returnUrlData } = useQuery({
    queryKey: ['payment-return-url', publicToken],
    queryFn: () => publicPaymentApi.getReturnUrl(publicToken),
    enabled: !!publicToken && order?.state === 1,
    retry: false,
  })
  const redirectTarget = safeExternalUrl(returnUrlData?.returnUrl)

  useEffect(() => {
    if (!redirectTarget) return
    const timer = setInterval(() => {
      setCountdown((prev) => {
        if (prev <= 1) {
          clearInterval(timer)
          window.location.href = redirectTarget
          return 0
        }
        return prev - 1
      })
    }, 1000)
    return () => clearInterval(timer)
  }, [redirectTarget])

  return (
    <div className="flex min-h-screen items-center justify-center bg-background p-4 sm:p-6">
      <div className="w-full max-w-md">
        <div className="mb-6 flex items-center justify-center gap-2.5">
          <div className="flex size-9 items-center justify-center rounded-[10px] bg-gradient-to-br from-[#2563eb] to-[#06b6d4] text-white"><WalletCards className="size-5" /></div>
          <div className="text-[17px] font-bold text-[var(--slate-900)]">安全收银台</div>
        </div>

        <Card className="p-7 text-center shadow-[0_16px_50px_-20px_rgba(15,23,42,0.18)] sm:p-8">
          <div className="mx-auto mb-5 flex size-16 items-center justify-center rounded-2xl bg-emerald-500/10 text-emerald-600">
            <CheckCircle2 className="size-9" strokeWidth={1.8} />
          </div>
          <h1 className="text-2xl font-bold tracking-[-0.025em] text-[var(--slate-900)]">支付成功</h1>
          <p className="mt-2 text-[13px] leading-6 text-muted-foreground">商户已收到您的付款，订单处理完成</p>

          <CardContent className="mt-7 space-y-5 p-0">
            <div className="info-surface space-y-3 p-4 text-left text-[13px]">
              <div className="flex items-center justify-between gap-4">
                <span className="text-muted-foreground">实付金额</span>
                <span className="text-lg font-bold text-primary" data-numeric="true">¥ {order?.reallyPrice || '-'}</span>
              </div>
              <div className="flex items-start justify-between gap-4 border-t border-border/55 pt-3">
                <span className="shrink-0 text-muted-foreground">商户单号</span>
                <span className="break-all text-right font-mono text-foreground">{order?.payId || '-'}</span>
              </div>
            </div>

            {redirectTarget && (
              <Button onClick={() => (window.location.href = redirectTarget)} className="h-11 w-full">
                <span>返回商户（{countdown}s）</span><ArrowRight className="size-4" />
              </Button>
            )}
            <div className="flex items-center justify-center gap-1.5 text-xs text-muted-foreground"><ShieldCheck className="size-3.5 text-emerald-500" />支付结果已由服务端安全核验</div>
          </CardContent>
        </Card>
      </div>
    </div>
  )
}
