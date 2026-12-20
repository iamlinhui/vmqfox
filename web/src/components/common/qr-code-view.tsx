import React from 'react'
import { QRCodeSVG } from 'qrcode.react'

interface QRCodeViewProps {
  url: string
  size?: number
  payType?: number // 1: 微信, 2: 支付宝
}

export const QRCodeView: React.FC<QRCodeViewProps> = ({ url, size = 200, payType }) => {
  return (
    <div className="relative flex w-fit max-w-full items-center justify-center rounded-xl border border-slate-200 bg-white p-3 shadow-[0_4px_16px_-8px_rgba(15,23,42,0.18)]">
      <QRCodeSVG
        value={url}
        size={size}
        level="M"
        includeMargin={false}
        bgColor="#FFFFFF"
        fgColor="#000000"
        className="max-w-full h-auto"
      />
      {payType && (
        <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
          <div className="flex size-9 items-center justify-center rounded-lg border border-slate-200 bg-white p-1.5 shadow-sm">
            {payType === 1 ? (
              <span className="text-xs font-bold text-emerald-600">微信</span>
            ) : (
              <span className="text-xs font-bold text-blue-600">支</span>
            )}
          </div>
        </div>
      )}
    </div>
  )
}
