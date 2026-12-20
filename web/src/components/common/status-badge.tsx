import React from 'react'
import { cn } from '@/lib/utils'

interface StatusBadgeProps {
  state: number
  stateText?: string
  className?: string
}

export const StatusBadge: React.FC<StatusBadgeProps> = ({ state, stateText, className }) => {
  let tone = 'bg-slate-500/10 text-slate-500'
  let text = stateText || '未知'
  if (state === 1) {
    tone = 'bg-emerald-500/10 text-emerald-600'
    text = stateText || '已支付'
  } else if (state === 0) {
    tone = 'bg-amber-500/10 text-amber-600'
    text = stateText || '等待支付'
  } else if (state === 2) {
    tone = 'bg-orange-500/10 text-orange-600'
    text = stateText || '通知失败'
  } else if (state === -1) {
    tone = 'bg-slate-500/10 text-slate-500'
    text = stateText || '已关闭'
  }

  return (
    <span className={cn('inline-flex items-center rounded-full px-2.5 py-1 text-xs font-medium leading-4', tone, className)}>
      <span className="status-dot">{text}</span>
    </span>
  )
}
