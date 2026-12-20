import React, { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { qrcodeApi } from '@/api'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Table, TableHeader, TableBody, TableHead, TableRow, TableCell } from '@/components/ui/table'
import { Switch } from '@/components/ui/switch'
import { QRCodeView } from '@/components/common/qr-code-view'
import { EmptyState } from '@/components/common/empty-state'
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog'
import { Plus, Trash2, QrCode, Eye, Upload } from 'lucide-react'
import { toast } from 'sonner'
import { decodeQRFromFile } from '@/lib/decode-qr'

interface QrcodesViewProps {
  type: 'wechat' | 'alipay'
}

export const QrcodesView: React.FC<QrcodesViewProps> = ({ type }) => {
  const queryClient = useQueryClient()
  const [page] = useState(1)
  const limit = 20
  const [dialogOpen, setDialogOpen] = useState(false)
  const [addPrice, setAddPrice] = useState('')
  const [addPayUrl, setAddPayUrl] = useState('')
  const [previewQr, setPreviewQr] = useState<string | null>(null)

  const isWechat = type === 'wechat'
  const payTypeName = isWechat ? '微信' : '支付宝'

  const { data, isLoading } = useQuery({
    queryKey: ['qrcodes-list', type, page],
    queryFn: () => qrcodeApi.list({ type, page, limit }),
  })

  const createMutation = useMutation({
    mutationFn: (params: { price: string; payUrl: string }) =>
      qrcodeApi.create({ type: isWechat ? 1 : 2, price: params.price, payUrl: params.payUrl }),
    onSuccess: () => {
      toast.success(`${payTypeName} 二维码添加成功`)
      setDialogOpen(false)
      setAddPrice('')
      setAddPayUrl('')
      queryClient.invalidateQueries({ queryKey: ['qrcodes-list', type] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '添加失败'),
  })

  const toggleStateMutation = useMutation({
    mutationFn: ({ id, state }: { id: number; state: number }) => qrcodeApi.setState(id, state),
    onSuccess: () => {
      toast.success('状态已更新')
      queryClient.invalidateQueries({ queryKey: ['qrcodes-list', type] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '状态切换失败'),
  })

  const deleteMutation = useMutation({
    mutationFn: (id: number) => qrcodeApi.delete(type, id),
    onSuccess: () => {
      toast.success('二维码已删除')
      queryClient.invalidateQueries({ queryKey: ['qrcodes-list', type] })
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '删除失败'),
  })

  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    if (!file) return
    const content = await decodeQRFromFile(file)
    if (content) {
      setAddPayUrl(content)
      toast.success('二维码识别成功')
    } else {
      toast.error('未能识别出有效的二维码内容，请手动输入')
    }
  }

  return (
    <div className="page-stack">
      <Card>
        <CardHeader className="flex-row items-center justify-between gap-4">
          <div className="flex min-w-0 items-center gap-3">
            <div className={`section-icon ${isWechat ? 'bg-emerald-500/10 text-emerald-600' : 'bg-blue-500/10 text-blue-600'}`}>
              <QrCode className="size-[18px]" />
            </div>
            <div className="min-w-0">
              <CardTitle className="truncate">{payTypeName}收款码库</CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">通用 / 固定金额码 · 共 {data?.total ?? 0} 个</p>
            </div>
          </div>

          <Dialog open={dialogOpen} onOpenChange={setDialogOpen}>
            <DialogTrigger asChild>
              <Button size="sm" className="shrink-0"><Plus className="size-4" />添加收款码</Button>
            </DialogTrigger>
            <DialogContent>
              <DialogHeader>
                <DialogTitle>添加 {payTypeName} 收款码</DialogTitle>
                <p className="text-[13px] text-muted-foreground">上传图片自动解析，或直接粘贴二维码原始内容</p>
              </DialogHeader>
              <div className="space-y-5 py-1">
                <div className="space-y-2">
                  <label className="form-label">收款金额（元）</label>
                  <Input placeholder="留空或填 0 表示通用任意金额二维码" value={addPrice} onChange={(e) => setAddPrice(e.target.value)} />
                  <p className="text-xs text-muted-foreground">固定金额码将优先用于相同金额的订单</p>
                </div>

                <div className="space-y-2">
                  <label className="form-label">上传二维码图片自动识别</label>
                  <div className="relative flex cursor-pointer flex-col items-center justify-center rounded-xl border border-dashed border-border bg-[var(--surface-2)] px-4 py-6 transition-colors hover:border-primary/40 hover:bg-accent/50">
                    <input type="file" accept="image/*" onChange={handleFileUpload} className="absolute inset-0 cursor-pointer opacity-0" />
                    <div className="mb-2 flex size-9 items-center justify-center rounded-lg bg-primary/10 text-primary"><Upload className="size-4" /></div>
                    <span className="text-[13px] font-medium">点击或拖拽上传收款码图片</span>
                    <span className="mt-1 text-xs text-muted-foreground">支持常见 PNG、JPG 图片</span>
                  </div>
                </div>

                <div className="space-y-2">
                  <label className="form-label">二维码原始链接 / 解析内容</label>
                  <Input placeholder={isWechat ? 'wxp://...' : 'https://qr.alipay.com/...'} value={addPayUrl} onChange={(e) => setAddPayUrl(e.target.value)} className="font-mono" />
                </div>

                <div className="flex justify-end gap-2 border-t border-border/60 pt-4">
                  <Button variant="outline" onClick={() => setDialogOpen(false)}>取消</Button>
                  <Button
                    onClick={() => createMutation.mutate({ price: addPrice || '0.00', payUrl: addPayUrl })}
                    disabled={!addPayUrl || createMutation.isPending}
                  >确认添加</Button>
                </div>
              </div>
            </DialogContent>
          </Dialog>
        </CardHeader>

        <CardContent>
          {isLoading ? (
            <EmptyState icon={QrCode} title="正在加载收款码" description="请稍候，正在读取码库配置" />
          ) : !data?.items?.length ? (
            <EmptyState icon={QrCode} title={`暂无${payTypeName}收款码`} description="点击右上角“添加收款码”，上传或粘贴第一个二维码" />
          ) : (
            <>
              <Table wrapperClassName="hidden md:block">
                <TableHeader>
                  <TableRow>
                    <TableHead>面额</TableHead>
                    <TableHead>二维码内容</TableHead>
                    <TableHead>启用状态</TableHead>
                    <TableHead className="text-right">操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {data.items.map((row) => (
                    <TableRow key={row.id}>
                      <TableCell className="whitespace-nowrap font-semibold text-primary" data-numeric="true">
                        {Number(row.price) > 0 ? `¥ ${row.price}` : '通用任意金额'}
                      </TableCell>
                      <TableCell>
                        <div className="max-w-md truncate font-mono text-sm text-muted-foreground" title={row.pay_url}>{row.pay_url}</div>
                      </TableCell>
                      <TableCell>
                        <div className="flex items-center gap-2.5">
                          <Switch
                            checked={row.state === 0}
                            onCheckedChange={(checked) => toggleStateMutation.mutate({ id: row.id, state: checked ? 0 : 1 })}
                            aria-label={`切换 ${row.price} 元收款码状态`}
                          />
                          <span className={`text-[13px] ${row.state === 0 ? 'text-emerald-600' : 'text-muted-foreground'}`}>
                            {row.state === 0 ? '已启用' : '已停用'}
                          </span>
                        </div>
                      </TableCell>
                      <TableCell className="text-right">
                        <div className="flex items-center justify-end gap-1">
                          <Button variant="ghost" size="sm" onClick={() => setPreviewQr(row.pay_url)}><Eye className="size-3.5" />预览</Button>
                          <Button
                            variant="ghost"
                            size="sm"
                            onClick={() => deleteMutation.mutate(row.id)}
                            disabled={deleteMutation.isPending}
                            className="text-destructive hover:bg-destructive/10 hover:text-destructive"
                          ><Trash2 className="size-3.5" /></Button>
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
                      <div className="m-card-title text-primary" data-numeric="true">{Number(row.price) > 0 ? `¥ ${row.price}` : '通用任意金额'}</div>
                      <span className={`status-dot text-xs font-medium ${row.state === 0 ? 'text-emerald-600' : 'text-muted-foreground'}`}>
                        {row.state === 0 ? '已启用' : '已停用'}
                      </span>
                    </div>
                    <div className="m-card-meta">
                      <div className="m-card-row"><span>二维码内容</span><span className="line-clamp-2 font-mono text-xs">{row.pay_url}</span></div>
                    </div>
                    <div className="m-card-actions">
                      <div className="mr-auto flex items-center gap-2 text-[13px] text-muted-foreground">
                        <Switch
                          checked={row.state === 0}
                          onCheckedChange={(checked) => toggleStateMutation.mutate({ id: row.id, state: checked ? 0 : 1 })}
                          aria-label={`切换 ${row.price} 元收款码状态`}
                        />启用
                      </div>
                      <Button variant="ghost" size="sm" onClick={() => setPreviewQr(row.pay_url)}><Eye className="size-3.5" />预览</Button>
                      <Button variant="ghost" size="sm" onClick={() => deleteMutation.mutate(row.id)} disabled={deleteMutation.isPending} className="text-destructive hover:bg-destructive/10 hover:text-destructive"><Trash2 className="size-3.5" />删除</Button>
                    </div>
                  </article>
                ))}
              </div>
            </>
          )}
        </CardContent>
      </Card>

      <Dialog open={!!previewQr} onOpenChange={() => setPreviewQr(null)}>
        <DialogContent className="max-w-sm">
          <DialogHeader className="text-center sm:text-center">
            <DialogTitle>{payTypeName} 收款码预览</DialogTitle>
            <p className="text-[13px] text-muted-foreground">请使用对应支付 App 扫码核验</p>
          </DialogHeader>
          <div className="flex justify-center py-3">
            {previewQr && <QRCodeView url={previewQr} size={220} payType={isWechat ? 1 : 2} />}
          </div>
        </DialogContent>
      </Dialog>
    </div>
  )
}
