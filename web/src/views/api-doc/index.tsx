import React from 'react'
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card'
import { BookOpen, Code2, ShieldAlert, Webhook, ArrowLeftRight } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'

const DocSection: React.FC<{
  number: number
  title: string
  icon: LucideIcon
  children: React.ReactNode
}> = ({ number, title, icon: Icon, children }) => (
  <section className="space-y-4 py-6 first:pt-0 last:pb-0">
    <h2 className="flex items-center gap-2.5 text-[15px] font-bold text-[var(--slate-900)]">
      <span className="section-icon !size-8"><Icon className="size-4" /></span>
      <span>{number}. {title}</span>
    </h2>
    <div className="space-y-3 pl-0 sm:pl-[42px]">{children}</div>
  </section>
)

const Endpoint: React.FC<{ method: 'POST' | 'GET'; children: React.ReactNode }> = ({ method, children }) => (
  <div className="code-block flex items-center gap-3">
    <span className={`rounded-md px-2 py-0.5 font-sans text-[11px] font-bold ${method === 'POST' ? 'bg-emerald-500/10 text-emerald-600' : 'bg-blue-500/10 text-blue-600'}`}>{method}</span>
    <span className="break-all">{children}</span>
  </div>
)

export const ApiDocView: React.FC = () => {
  return (
    <div className="page-stack">
      <Card>
        <CardHeader className="border-b border-border/60">
          <div className="flex items-center gap-3">
            <div className="section-icon"><BookOpen className="size-[18px]" /></div>
            <div>
              <CardTitle>支付 API 协议对接文档</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">商户系统发起支付、验证签名与接收异步回调指南</p>
            </div>
          </div>
        </CardHeader>
        <CardContent className="divide-y divide-border/60 text-sm">
          <DocSection number={1} title="创建订单接口" icon={Code2}>
            <Endpoint method="POST">/api/order/create</Endpoint>
            <div className="space-y-2 text-[13px] leading-6 text-muted-foreground">
              <p>请求参数：<code className="text-foreground">payId</code>（商户唯一订单号）、<code className="text-foreground">type</code>（1 微信 / 2 支付宝）、<code className="text-foreground">price</code>（两位小数字符串）、<code className="text-foreground">param</code>、<code className="text-foreground">notifyUrl</code>、<code className="text-foreground">returnUrl</code> 与 <code className="text-foreground">sign</code>。</p>
              <p>通知与回跳地址留空时使用系统默认值，但签名必须按<strong className="text-foreground">实际提交的值</strong>计算，留空即以空字符串参与签名。</p>
              <p>响应 <code className="text-foreground">data</code> 包含 <code className="text-foreground">publicToken</code> 与 <code className="text-foreground">redirectUrl</code>，请引导买家访问 <code className="text-foreground">redirectUrl</code>。传入 <code className="text-foreground">isHtml=1</code> 时后端直接返回跳转页面。</p>
            </div>
          </DocSection>

          <DocSection number={2} title="V2 签名算法（HMAC-SHA-256）" icon={ShieldAlert}>
            <div className="code-block space-y-2">
              <div className="text-muted-foreground">// 建单签名域，字段顺序固定，密钥不拼入明文</div>
              <div className="break-all font-semibold text-primary">canonical = "payId=" + payId + "&amp;param=" + param + "&amp;type=" + type + "&amp;price=" + price + "&amp;notifyUrl=" + notifyUrl + "&amp;returnUrl=" + returnUrl</div>
              <div>sign = HMAC_SHA256(canonical, key) 的小写十六进制</div>
            </div>
            <div className="rounded-xl border border-amber-500/20 bg-amber-500/[0.07] p-3.5 text-[13px] leading-6 text-amber-700">
              旧版 V1（MD5 拼接 <code>payId + param + type + price + key</code>）已停止受理。服务端会返回明确的升级提示，不会放行。
            </div>
          </DocSection>

          <DocSection number={3} title="异步通知回调（Webhook）" icon={Webhook}>
            <div className="space-y-2 text-[13px] leading-6 text-muted-foreground">
              <p>买家付款后，系统向 <code className="text-foreground">notifyUrl</code> 推送订单字段与签名。商户处理成功后必须返回纯文本 <code className="text-foreground">success</code>，其它响应视为失败并进入重试。</p>
              <p>回调 <code className="text-foreground">payId</code> 是商户订单号，请以它为对账主键。出站通知默认仅允许 HTTPS，且拒绝内网地址。</p>
            </div>
            <div className="code-block space-y-2">
              <div className="text-muted-foreground">// 回调与同步回跳共用同一签名域</div>
              <div className="break-all font-semibold text-primary">canonical = "payId=" + payId + "&amp;param=" + param + "&amp;type=" + type + "&amp;price=" + price + "&amp;reallyPrice=" + reallyPrice</div>
              <div>sign = HMAC_SHA256(canonical, key) 的小写十六进制</div>
            </div>
          </DocSection>

          <DocSection number={4} title="收银台查询与同步回跳" icon={ArrowLeftRight}>
            <div className="space-y-2">
              <Endpoint method="GET">/api/order/get/&#123;publicToken&#125;</Endpoint>
              <Endpoint method="GET">/api/order/check/&#123;publicToken&#125;</Endpoint>
              <Endpoint method="GET">/api/order/return-url/&#123;publicToken&#125;</Endpoint>
            </div>
            <div className="space-y-2 text-[13px] leading-6 text-muted-foreground">
              <p><code className="text-foreground">publicToken</code> 是高熵随机凭据，只能放在路径中，不要写入日志或第三方统计。</p>
              <p>回跳地址只能通过 <code className="text-foreground">return-url</code> 接口获取，且服务端仅在订单已支付时签发；公开订单响应不包含回跳地址、透传参数与通知地址。</p>
            </div>
          </DocSection>
        </CardContent>
      </Card>
    </div>
  )
}
