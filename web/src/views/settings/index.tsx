import React, { useState, useEffect } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { settingsApi, SystemSettings } from '@/api'
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { CopyButton } from '@/components/common/copy-button'
import { QRCodeView } from '@/components/common/qr-code-view'
import { decodeQRFromFile } from '@/lib/decode-qr'
import { Settings, Key, Shield, RefreshCw, Save, QrCode, Upload, SlidersHorizontal } from 'lucide-react'
import { toast } from 'sonner'

interface FallbackQrFieldProps {
  label: string
  payType: 1 | 2
  placeholder: string
  value: string
  onChange: (value: string) => void
}

const FallbackQrField: React.FC<FallbackQrFieldProps> = ({ label, payType, placeholder, value, onChange }) => {
  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    const content = await decodeQRFromFile(file)
    if (content) {
      onChange(content)
      toast.success('二维码识别成功')
    } else {
      toast.error('未能识别出有效的二维码内容，请手动输入')
    }
  }

  return (
    <div className="info-surface space-y-3 p-4">
      <div className="flex items-center justify-between gap-2">
        <label className="form-label">{label}</label>
        <Button variant="ghost" size="sm" asChild className="h-7 cursor-pointer px-2">
          <label><Upload className="size-3.5" />上传识别<input type="file" accept="image/*" onChange={handleFileUpload} className="hidden" /></label>
        </Button>
      </div>
      <Input value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} className="bg-card font-mono text-[13px]" />
      {value && <div className="flex justify-center pt-2"><QRCodeView url={value} size={120} payType={payType} /></div>}
    </div>
  )
}

export const SettingsView: React.FC = () => {
  const queryClient = useQueryClient()
  const { data } = useQuery({ queryKey: ['system-settings'], queryFn: settingsApi.get })
  const [formData, setFormData] = useState<Partial<SystemSettings>>({
    user: '', pass: '', notifyUrl: '', returnUrl: '', key: '', close: '5', payQf: '1', wxpay: '', zfbpay: '',
  })

  useEffect(() => {
    if (data) {
      setFormData({
        user: data.user || '', pass: '', notifyUrl: data.notifyUrl || '', returnUrl: data.returnUrl || '',
        key: data.key || '', close: data.close || '5', payQf: data.payQf || '1', wxpay: data.wxpay || '', zfbpay: data.zfbpay || '',
      })
    }
  }, [data])

  const updateMutation = useMutation({
    mutationFn: (values: Partial<SystemSettings>) => settingsApi.update(values),
    onSuccess: () => {
      toast.success('系统配置已成功保存')
      queryClient.invalidateQueries({ queryKey: ['system-settings'] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '保存配置失败'),
  })

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    updateMutation.mutate(formData)
  }

  const generateRandomKey = () => {
    const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'
    const randomBytes = new Uint32Array(32)
    crypto.getRandomValues(randomBytes)
    let res = ''
    for (let i = 0; i < randomBytes.length; i++) res += chars.charAt(randomBytes[i] % chars.length)
    setFormData((prev) => ({ ...prev, key: res }))
  }

  return (
    <form onSubmit={handleSubmit} className="page-stack">
      <Card className="flex flex-col gap-4 p-4 sm:flex-row sm:items-center sm:justify-between sm:px-5">
        <div className="flex items-center gap-3">
          <div className="section-icon"><Settings className="size-[18px]" /></div>
          <div>
            <div className="text-sm font-semibold text-[var(--slate-900)]">全局系统配置</div>
            <div className="mt-0.5 text-xs text-muted-foreground">管理商户接入、收款策略与管理员安全设置</div>
          </div>
        </div>
        <Button type="submit" disabled={updateMutation.isPending} className="w-full sm:w-auto">
          <Save className="size-4" />{updateMutation.isPending ? '正在保存...' : '保存全部配置'}
        </Button>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <div className="section-icon"><Key className="size-[18px]" /></div>
            <div>
              <CardTitle>商户接入配置</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">通讯密钥用于监控端和商户系统的 HMAC 签名验证</p>
            </div>
          </div>
        </CardHeader>
        <CardContent className="space-y-5">
          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label htmlFor="merchant-key" className="form-label">商户通讯密钥（Key）</label>
              <div className="flex items-center gap-1">
                <CopyButton text={formData.key || ''} label="商户 Key" />
                <Button type="button" variant="ghost" size="sm" onClick={generateRandomKey}><RefreshCw className="size-3.5" />随机生成</Button>
              </div>
            </div>
            <Input id="merchant-key" value={formData.key} onChange={(e) => setFormData({ ...formData, key: e.target.value })} placeholder="用于与监控端及商户系统进行签名验证的密钥" className="font-mono text-[13px]" />
            <p className="text-xs leading-5 text-muted-foreground">请妥善保管此密钥，不要提交到代码仓库或暴露给买家。</p>
          </div>

          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className="space-y-2">
              <label htmlFor="notify-url" className="form-label">默认异步通知 URL（Notify URL）</label>
              <Input id="notify-url" value={formData.notifyUrl} onChange={(e) => setFormData({ ...formData, notifyUrl: e.target.value })} placeholder="https://merchant.example.com/notify" />
              <p className="text-xs text-muted-foreground">支付成功后服务端向该地址发送回调</p>
            </div>
            <div className="space-y-2">
              <label htmlFor="return-url" className="form-label">默认同步跳转 URL（Return URL）</label>
              <Input id="return-url" value={formData.returnUrl} onChange={(e) => setFormData({ ...formData, returnUrl: e.target.value })} placeholder="https://merchant.example.com/return" />
              <p className="text-xs text-muted-foreground">买家支付完成后返回的商户页面</p>
            </div>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <div className="section-icon"><SlidersHorizontal className="size-[18px]" /></div>
            <div>
              <CardTitle>订单与收款策略</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">设置订单有效期、金额区分方式及默认兜底收款码</p>
            </div>
          </div>
        </CardHeader>
        <CardContent className="space-y-6">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className="space-y-2">
              <label htmlFor="order-close" className="form-label">订单超时自动关闭（分钟）</label>
              <Input id="order-close" type="number" value={formData.close} onChange={(e) => setFormData({ ...formData, close: e.target.value })} placeholder="默认 5 分钟" />
            </div>
            <div className="space-y-2">
              <label htmlFor="price-strategy" className="form-label">金额区分策略（payQf）</label>
              <select id="price-strategy" value={formData.payQf} onChange={(e) => setFormData({ ...formData, payQf: e.target.value })} className="console-select">
                <option value="1">递增区分金额（+0.01、+0.02…）</option>
                <option value="2">递减区分金额（-0.01、-0.02…）</option>
              </select>
            </div>
          </div>

          <div className="border-t border-border/60 pt-5">
            <div className="mb-1 flex items-center gap-2 text-sm font-semibold text-[var(--slate-900)]"><QrCode className="size-4 text-primary" />默认收款码（兜底）</div>
            <p className="mb-4 text-[13px] text-muted-foreground">码库中没有匹配的固定金额码或通用码时使用</p>
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
              <FallbackQrField label="微信默认收款码（wxpay）" payType={1} placeholder="wxp://..." value={formData.wxpay || ''} onChange={(value) => setFormData((prev) => ({ ...prev, wxpay: value }))} />
              <FallbackQrField label="支付宝默认收款码（zfbpay）" payType={2} placeholder="https://qr.alipay.com/..." value={formData.zfbpay || ''} onChange={(value) => setFormData((prev) => ({ ...prev, zfbpay: value }))} />
            </div>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <div className="section-icon"><Shield className="size-[18px]" /></div>
            <div>
              <CardTitle>管理员安全</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">更新控制台登录凭据，密码留空则保持不变</p>
            </div>
          </div>
        </CardHeader>
        <CardContent>
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className="space-y-2">
              <label htmlFor="admin-username" className="form-label">管理员用户名</label>
              <Input id="admin-username" value={formData.user} onChange={(e) => setFormData({ ...formData, user: e.target.value })} placeholder="管理员用户名" autoComplete="username" />
            </div>
            <div className="space-y-2">
              <label htmlFor="admin-password" className="form-label">新密码（留空则不修改）</label>
              <Input id="admin-password" type="password" value={formData.pass} onChange={(e) => setFormData({ ...formData, pass: e.target.value })} placeholder="不修改请留空" autoComplete="new-password" />
            </div>
          </div>
        </CardContent>
      </Card>
    </form>
  )
}
