import React from 'react'
import type { LucideIcon } from 'lucide-react'

interface EmptyStateProps {
  icon: LucideIcon
  title: string
  description?: string
}

export const EmptyState: React.FC<EmptyStateProps> = ({ icon: Icon, title, description }) => (
  <div className="empty-state">
    <Icon className="size-12 text-slate-300" strokeWidth={1.35} />
    <div className="empty-title">{title}</div>
    {description && <div className="empty-sub">{description}</div>}
  </div>
)
