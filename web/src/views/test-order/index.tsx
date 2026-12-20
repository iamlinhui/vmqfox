import React, { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { settingsApi, publicPaymentApi } from '@/api'
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Send, ExternalLink, RefreshCw, ShieldCheck, Info, CheckCircle2 } from 'lucide-react'
import { toast } from 'sonner'

async function hmacSha256Hex(canonical: string, secret: string): Promise<string> {
  const encoder = new TextEncoder()
  const cryptoKey = await crypto.subtle.importKey(
    'raw', encoder.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']
  )
  const signature = await crypto.subtle.sign('HMAC', cryptoKey, encoder.encode(canonical))
  return Array.from(new Uint8Array(signature)).map((b) => b.toString(16).padStart(2, '0')).join('')
}

// 与 Go payment.CreateSignV2 保持逐字节一致。
function buildCreateCanonical(fields: {
  payId: string
  param: string
  type: string
  price: string
  notifyUrl: string
  returnUrl: string
}): string {
  return `payId=${fields.payId}&param=${fields.param}&type=${fields.type}&price=${fields.price}&notifyUrl=${fields.notifyUrl}&returnUrl=${fields.returnUrl}`
}

export const TestOrderView: React.FC = () => {
  const { data: settings } = useQuery({ queryKey: ['system-settings'], queryFn: settingsApi.get })
  const [payId, setPayId] = useState(`TEST_${Date.now()}`)
  const [payType, setPayType] = useState<number>(1)
  const [price, setPrice] = useState<string>('0.01')
  const [param, setParam] = useState<string>('test_param')
  const [loading, setLoading] = useState(false)

  const handleCreateOrder = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!settings?.key) {
      toast.error('未获取到系统商户通信密钥，请先在系统设置中配置')
      return
    }
    setLoading(true)
    try {
      const typeText = String(payType)
      const notifyUrl = settings.notifyUrl || ''
      const returnUrl = settings.returnUrl || ''
      const canonical = buildCreateCanonical({ payId, param, type: typeText, price, notifyUrl, returnUrl })
      const sign = await hmacSha256Hex(canonical, settings.key)
      const res = await publicPaymentApi.createTestOrder({ payId, type: payType, price, param, notifyUrl, returnUrl, sign })
      if (res?.publicToken) {
        toast.success('测试订单创建成功，正在打开收银台...')
        window.open(`/#/payment/${encodeURIComponent(res.publicToken)}`, '_blank', 'noopener')
        setPayId(`TEST_${Date.now()}`)
      }
    } catch (err) {
      toast.error(err instanceof Error ? err.message : '发起测试订单失败')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="grid grid-cols-1 items-start gap-5 xl:grid-cols-3">
      <Card className="xl:col-span-2">
        <CardHeader>
          <div className="flex items-center gap-3">
            <div className="section-icon"><Send className="size-[18px]" /></div>
            <div>
              <CardTitle>发起测试订单</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">模拟商户下单，自动计算 V2 签名并在新窗口打开收银台</p>
            </div>
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={handleCreateOrder} className="space-y-5">
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <label htmlFor="test-pay-id" className="form-label">自定义商户单号（payId）</label>
                <Button type="button" variant="ghost" size="sm" onClick={() => setPayId(`TEST_${Date.now()}`)}><RefreshCw className="size-3.5" />重新生成</Button>
              </div>
              <Input id="test-pay-id" value={payId} onChange={(e) => setPayId(e.target.value)} placeholder="商户订单号" className="font-mono" required />
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div className="space-y-2">
                <label htmlFor="test-pay-type" className="form-label">支付渠道</label>
                <select id="test-pay-type" value={payType} onChange={(e) => setPayType(Number(e.target.value))} className="console-select">
                  <option value={1}>微信支付（1）</option>
                  <option value={2}>支付宝（2）</option>
                </select>
              </div>
              <div className="space-y-2">
                <label htmlFor="test-price" className="form-label">支付金额（元）</label>
                <Input id="test-price" value={price} onChange={(e) => setPrice(e.target.value)} placeholder="0.01" inputMode="decimal" required />
              </div>
            </div>

            <div className="space-y-2">
              <label htmlFor="test-param" className="form-label">商户自定义透传参数（param）</label>
              <Input id="test-param" value={param} onChange={(e) => setParam(e.target.value)} placeholder="透传参数，将在异步通知时原样返回" />
            </div>

            <div className="info-surface space-y-3 p-4 text-[13px]">
              <div className="flex items-center gap-2 font-semibold text-[var(--slate-900)]"><ShieldCheck className="size-4 text-primary" />参与签名的系统配置</div>
              <div className="flex flex-col gap-1 sm:flex-row sm:justify-between">
                <span className="text-muted-foreground">notifyUrl</span>
                <span className="truncate font-mono text-foreground sm:max-w-[70%] sm:text-right" title={settings?.notifyUrl}>{settings?.notifyUrl || '（未配置，以空字符串签名）'}</span>
              </div>
              <div className="flex flex-col gap-1 sm:flex-row sm:justify-between">
                <span className="text-muted-foreground">returnUrl</span>
                <span className="truncate font-mono text-foreground sm:max-w-[70%] sm:text-right" title={settings?.returnUrl}>{settings?.returnUrl || '（未配置，以空字符串签名）'}</span>
              </div>
            </div>

            <Button type="submit" disabled={loading} className="mt-1 h-11 w-full">
              <ExternalLink className="size-4" />{loading ? '正在生成订单...' : '生成订单并打开收银台'}
            </Button>
          </form>
        </CardContent>
      </Card>

      <div className="space-y-5">
        <Card>
          <CardHeader>
            <div className="flex items-center gap-3">
              <div className="section-icon"><Info className="size-[18px]" /></div>
              <CardTitle>测试前检查</CardTitle>
            </div>
          </CardHeader>
          <CardContent className="space-y-4 text-[13px] leading-6 text-muted-foreground">
            <div className="flex items-start gap-3">
              <CheckCircle2 className={`mt-1 size-4 shrink-0 ${settings?.key ? 'text-emerald-500' : 'text-amber-500'}`} />
              <div><div className="font-medium text-foreground">商户通讯密钥</div><div>{settings?.key ? '已配置，可自动完成签名' : '尚未配置，请先到系统设置中填写'}</div></div>
            </div>
            <div className="flex items-start gap-3">
              <CheckCircle2 className="mt-1 size-4 shrink-0 text-primary" />
              <div><div className="font-medium text-foreground">可用收款码</div><div>请确认所选渠道的码库或默认兜底码已配置</div></div>
            </div>
            <div className="flex items-start gap-3">
              <CheckCircle2 className="mt-1 size-4 shrink-0 text-primary" />
              <div><div className="font-medium text-foreground">监控端在线</div><div>真实到账核销需要 Android 监控端保持心跳</div></div>
            </div>
          </CardContent>
        </Card>

        <Card className="border-primary/15 bg-primary/[0.035]">
          <CardContent className="text-[13px] leading-6 text-muted-foreground">
            <div className="mb-2 text-sm font-semibold text-[var(--slate-900)]">关于测试订单</div>
            此操作会创建真实待支付订单并占用对应金额锁，但不会自动完成付款。测试结束后可在订单管理中关闭或删除。
          </CardContent>
        </Card>
      </div>
    </div>
  )
}
