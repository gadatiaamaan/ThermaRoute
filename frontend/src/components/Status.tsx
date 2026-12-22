import { CircleCheck, CircleX, Eye, OctagonAlert, PackageCheck, TriangleAlert } from 'lucide-react'
import type { RiskLevel } from '../data/types'

/** Each level has a color, an icon and a word, so it never depends on color alone. */
export const levels: Record<RiskLevel, { label: string; color: string; Icon: typeof Eye }> = {
  OK: { label: 'On track', color: 'var(--good)', Icon: CircleCheck },
  WATCH: { label: 'Watch', color: 'var(--warning)', Icon: Eye },
  AT_RISK: { label: 'At risk', color: 'var(--serious)', Icon: TriangleAlert },
  CRITICAL: { label: 'Critical', color: 'var(--critical)', Icon: OctagonAlert },
  RUINED: { label: 'Ruined', color: 'var(--critical)', Icon: CircleX },
  DELIVERED: { label: 'Delivered', color: 'var(--neutral)', Icon: PackageCheck },
}

export function Status({ level, chance }: { level: RiskLevel; chance?: number | null }) {
  const { label, color, Icon } = levels[level]
  return (
    <span className="status">
      <Icon size={14} color={color} aria-hidden />
      {label}
      {chance != null && level !== 'DELIVERED' && level !== 'RUINED' && <span className="muted num">{Math.round(chance * 100)}%</span>}
    </span>
  )
}

export const severities = {
  CRITICAL: { color: 'var(--critical)', Icon: OctagonAlert },
  HIGH: { color: 'var(--serious)', Icon: TriangleAlert },
  MEDIUM: { color: 'var(--warning)', Icon: Eye },
}
