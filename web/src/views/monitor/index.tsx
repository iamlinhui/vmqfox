import React from 'react'
import { useQuery } from '@tanstack/react-query'
import { monitorApi, settingsApi } from '@/api'
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { QRCodeView } from '@/components/common/qr-code-view'
import { CopyButton } from '@/components/common/copy-button'
import { Activity, Heart, Radio, ShieldCheck, CheckCircle2, AlertTriangle, XCircle, Download, Smartphone } from 'lucide-react'
import dayjs from 'dayjs'

const formatTimestamp = (val: string | number | undefined) => {
  if (!val || val === '0' || val === 0 || val === '') return '暂无记录'
  const num = typeof val === 'string' ? parseInt(val, 10) : val
  if (isNaN(num) || num <= 0) return '暂无记录'
  const timestamp = num < 10000000000 ? num * 1000 : num
  return dayjs(timestamp).format('YYYY-MM-DD HH:mm:ss')
}

export const MonitorView: React.FC = () => {
  const { data: monitorData } = useQuery({
    queryKey: ['monitor-status'],
    queryFn: monitorApi.get,
    refetchInterval: 5000,
  })
  const { data: settingsData } = useQuery({ queryKey: ['system-settings'], queryFn: settingsApi.get })

  // 在线状态完全以后端 jkstate 为准，避免与下单门禁产生判定漂移。
  const monitorState = monitorData?.jkstate
  let statusText = '未绑定或暂无心跳'
  let statusDescription = '等待监控端完成配置'
  let statusColor = 'text-amber-600'
  let statusBg = 'bg-amber-500/10'
  let StatusIcon = AlertTriangle

  if (monitorState === '1') {
    statusText = '监控端运行正常'
    statusDescription = '连接稳定，正在接收心跳'
    statusColor = 'text-emerald-600'
    statusBg = 'bg-emerald-500/10'
    StatusIcon = CheckCircle2
  } else if (monitorState === '0') {
    statusText = '监控端已掉线'
    statusDescription = '请检查手机 App 是否存活'
    statusColor = 'text-destructive'
    statusBg = 'bg-destructive/10'
    StatusIcon = XCircle
  }

  // 配置码携带当前页面协议。新版 App 按最后一个 `/` 分隔主机与密钥，
  // 因此 https://pay.example.com/key 与旧的 host:port/key 均可解析。
  const origin = window.location.origin
  const key = settingsData?.key || ''
  const configString = key ? `${origin}/${key}` : ''

  return (
    <div className="page-stack">
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        <Card className="p-5">
          <div className="flex items-center gap-4">
            <div className={`flex size-12 shrink-0 items-center justify-center rounded-xl ${statusBg} ${statusColor}`}><StatusIcon className="size-5" /></div>
            <div className="min-w-0">
              <div className="text-[13px] text-muted-foreground">监控端运行状态</div>
              <div className={`status-dot mt-1.5 text-sm font-semibold ${statusColor}`}>{statusText}</div>
              <div className="mt-1 text-xs text-muted-foreground">{statusDescription}</div>
            </div>
          </div>
        </Card>

        <Card className="p-5">
          <div className="flex items-center gap-4">
            <div className="flex size-12 shrink-0 items-center justify-center rounded-xl bg-emerald-500/10 text-emerald-600"><Heart className="size-5" /></div>
            <div className="min-w-0">
              <div className="text-[13px] text-muted-foreground">最近一次心跳</div>
              <div className="mt-1.5 font-mono text-sm font-semibold text-foreground">{formatTimestamp(monitorData?.lastheart)}</div>
              <div className="mt-1 text-xs text-muted-foreground">每 5 秒自动同步状态</div>
            </div>
          </div>
        </Card>

        <Card className="p-5">
          <div className="flex items-center gap-4">
            <div className="flex size-12 shrink-0 items-center justify-center rounded-xl bg-primary/10 text-primary"><Radio className="size-5" /></div>
            <div className="min-w-0">
              <div className="text-[13px] text-muted-foreground">最近一次收款推送</div>
              <div className="mt-1.5 font-mono text-sm font-semibold text-foreground">{formatTimestamp(monitorData?.lastpay)}</div>
              <div className="mt-1 text-xs text-muted-foreground">微信 / 支付宝到账通知</div>
            </div>
          </div>
        </Card>
      </div>

      <div className="grid grid-cols-1 gap-5 xl:grid-cols-3">
        <Card>
          <CardHeader className="items-center text-center">
            <div className="section-icon"><Smartphone className="size-[18px]" /></div>
            <div>
              <CardTitle>App 扫码快捷配置</CardTitle>
              <p className="mt-1 text-[13px] leading-5 text-muted-foreground">使用监控端 App 扫一扫，自动绑定服务器与通讯密钥</p>
            </div>
          </CardHeader>
          <CardContent className="flex flex-col items-center gap-4">
            {configString ? (
              <QRCodeView url={configString} size={180} />
            ) : (
              <div className="flex size-[206px] items-center justify-center rounded-xl border border-dashed border-border bg-[var(--surface-2)] px-6 text-center text-[13px] leading-6 text-muted-foreground">
                请先在系统设置中配置商户通讯密钥
              </div>
            )}
            {configString && (
              <div className="info-surface flex w-full items-center justify-between gap-2 p-2.5 text-[13px]">
                <span className="min-w-0 truncate font-mono text-muted-foreground">{configString}</span>
                <CopyButton text={configString} label="配置参数" />
              </div>
            )}
          </CardContent>
        </Card>

        <Card className="xl:col-span-2">
          <CardHeader>
            <div className="flex items-center gap-3">
              <div className="section-icon"><Activity className="size-[18px]" /></div>
              <div>
                <CardTitle>Android 监控端对接</CardTitle>
                <p className="mt-1 text-[13px] text-muted-foreground">安装配套 vmqApk，在专用安卓手机上监听收款通知</p>
              </div>
            </div>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className="info-surface p-5">
              <div className="flex items-center gap-2 text-sm font-semibold text-[var(--slate-900)]"><ShieldCheck className="size-4 text-primary" />配置与保活步骤</div>
              <ol className="mt-4 space-y-3 text-[13px] leading-6 text-muted-foreground">
                {[
                  '安装系统配套的 Android 监控端 App（vmqApk）。',
                  '授予「通知监听权限」，并加入「电池白名单 / 无限制运行」。',
                  '扫描左侧二维码，或手动填写主机与通讯密钥。',
                  '点击「保存并启动监控」，确认状态变绿且出现实时心跳。',
                ].map((text, index) => (
                  <li key={text} className="flex gap-3">
                    <span className="flex size-5 shrink-0 items-center justify-center rounded-md bg-primary/10 text-[11px] font-semibold text-primary">{index + 1}</span>
                    <span>{text}</span>
                  </li>
                ))}
              </ol>
              <div className="mt-4 border-t border-border/60 pt-3 text-xs leading-5 text-muted-foreground">
                配置格式为 <span className="font-mono text-foreground">http(s)://主机[:端口]/通讯密钥</span>。本机调试请使用局域网 IP，不要使用 localhost；新版监控端会根据二维码中的协议使用 HTTP 或 HTTPS。
              </div>
            </div>

            <div className="flex flex-col gap-4 rounded-xl border border-primary/15 bg-primary/[0.04] p-4 sm:flex-row sm:items-center sm:justify-between">
              <div>
                <div className="text-sm font-semibold text-[var(--slate-900)]">配套客户端</div>
                <div className="mt-1 text-[13px] text-muted-foreground">支持微信与支付宝官方通知监听</div>
              </div>
              <Button asChild className="shrink-0">
                <a href="https://github.com/iamlinhui/vmqfox/releases/download/apk/app-release.apk" target="_blank" rel="noopener noreferrer">
                  <Download className="size-4" />下载最新版 APK
                </a>
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  )
}
