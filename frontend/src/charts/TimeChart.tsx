import { useMemo, useState } from 'react'
import { clockTicks, linear, nice, ticks } from './scale'
import { useWidth } from './useWidth'

export interface Series {
  name: string
  color: string
  /** [minute, value] in order of minute. Missing stretches are left as gaps. */
  points: [number, number][]
  format: (value: number) => string
  /** Draw as steps, for values that hold until the next one, such as forecasts. */
  step?: boolean
  /** A step series holds its last value up to this minute and no further, for one that has stopped. */
  until?: number
}

/** A moment marked with a dashed vertical line, such as when a shipment was ruined. */
export interface Marker {
  minute: number
  label: string
}

export interface Reference {
  value: number
  label: string
}

interface Props {
  series: Series[]
  references?: Reference[]
  markers?: Marker[]
  /** The time of minute 0, in milliseconds. With it, the time axis is ticked on round clock times. */
  origin?: number
  /** Minutes to show, and the minute that is "now". Past it nothing is drawn. */
  domain: [number, number]
  now?: number
  yDomain?: [number, number]
  height?: number
  minuteLabel: (minute: number) => string
  axisLabel: (minute: number) => string
  yTick?: (value: number) => string
  ariaLabel: string
}

const MARGIN = { top: 10, right: 110, bottom: 24, left: 44 }
const GAP = 20

/**
 * Lines over time, with a crosshair and tooltip on hover, named at their ends, and dashed reference lines for
 * limits. One y axis only.
 */
export function TimeChart({ series, references = [], markers = [], origin, domain, now, yDomain, height = 200, minuteLabel, axisLabel, yTick, ariaLabel }: Props) {
  const [ref, width] = useWidth<HTMLDivElement>()
  const [hover, setHover] = useState<number | null>(null)
  const end = now ?? domain[1]
  const visible = useMemo(
    () => series.map((s) => ({ ...s, points: s.points.filter((p) => p[0] >= domain[0] && p[0] <= end) })),
    [series, domain, end],
  )
  const values = visible.flatMap((s) => s.points.map((p) => p[1])).concat(references.map((r) => r.value))
  const y0 = yDomain ?? nice([Math.min(...values, Infinity) === Infinity ? 0 : Math.min(...values), values.length ? Math.max(...values) : 1])
  const innerW = Math.max(100, width - MARGIN.left - MARGIN.right)
  const innerH = height - MARGIN.top - MARGIN.bottom
  const x = linear(domain, [0, innerW])
  const y = linear(y0, [innerH, 0])
  const tickCount = Math.max(2, Math.floor(innerW / 90))
  const xTicks = origin == null ? ticks(domain, tickCount) : clockTicks(domain, tickCount, origin)
  const yTicks = ticks(y0, 4)

  function path(s: Series) {
    let d = ''
    let previous: [number, number] | null = null
    for (const p of s.points) {
      const broken = previous == null || p[0] - previous[0] > GAP
      if (broken) d += `M${x(p[0])},${y(p[1])}`
      else if (s.step && previous) d += `H${x(p[0])}V${y(p[1])}`
      else d += `L${x(p[0])},${y(p[1])}`
      previous = p
    }
    const holdTo = Math.min(end, s.until ?? end)
    if (s.step && previous && holdTo > previous[0]) d += `H${x(holdTo)}`
    return d
  }

  const valueAt = (s: Series, minute: number) => {
    let found: [number, number] | null = null
    for (const p of s.points) {
      if (p[0] <= minute) found = p
      else break
    }
    if (!found || (!s.step && minute - found[0] > GAP) || (s.until != null && minute > s.until)) return null
    return found[1]
  }

  const ends = visible
    .map((s) => ({ s, last: s.points[s.points.length - 1] }))
    .filter((e) => e.last)
    .map((e) => ({ ...e, y: y(e.last[1]) }))
    .sort((a, b) => a.y - b.y)
  for (let i = 1; i < ends.length; i++) if (ends[i].y - ends[i - 1].y < 14) ends[i].y = ends[i - 1].y + 14

  return (
    <div className="chart" ref={ref}>
      <svg width={width} height={height} role="img" aria-label={ariaLabel}
        onMouseMove={(e) => {
          const box = e.currentTarget.getBoundingClientRect()
          const px = e.clientX - box.left - MARGIN.left
          const minute = domain[0] + (px / innerW) * (domain[1] - domain[0])
          setHover(minute >= domain[0] && minute <= end ? minute : null)
        }}
        onMouseLeave={() => setHover(null)}>
        <g transform={`translate(${MARGIN.left},${MARGIN.top})`}>
          {yTicks.map((t) => (
            <g key={t}>
              <line x1={0} x2={innerW} y1={y(t)} y2={y(t)} stroke="var(--grid)" />
              <text x={-8} y={y(t)} dy="0.32em" textAnchor="end" className="num">{yTick ? yTick(t) : t}</text>
            </g>
          ))}
          <line x1={0} x2={innerW} y1={innerH} y2={innerH} stroke="var(--axis)" />
          {xTicks.map((t) => (
            <text key={t} x={x(t)} y={innerH + 16} textAnchor="middle">{axisLabel(t)}</text>
          ))}
          {references.map((r) => (
            <g key={r.label}>
              <line x1={0} x2={innerW} y1={y(r.value)} y2={y(r.value)} stroke="var(--ink-2)" strokeWidth={1.5} strokeDasharray="6 4" />
              <text x={innerW + 6} y={y(r.value)} dy="0.32em">{r.label}</text>
            </g>
          ))}
          {markers.filter((m) => m.minute >= domain[0] && m.minute <= end).map((m) => (
            <g key={m.label}>
              <line x1={x(m.minute)} x2={x(m.minute)} y1={0} y2={innerH} stroke="var(--ink-2)" strokeWidth={1.5} strokeDasharray="6 4" />
              <text x={x(m.minute) - 4} y={10} textAnchor="end">{m.label}</text>
            </g>
          ))}
          {visible.map((s) => (
            <path key={s.name} d={path(s)} fill="none" stroke={s.color} strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" />
          ))}
          {ends.map(({ s, last, y: labelY }) => (
            <g key={s.name}>
              <circle cx={x(last[0])} cy={y(last[1])} r={4} fill={s.color} stroke="var(--surface)" strokeWidth={2} />
              {visible.length > 1 && <text x={x(last[0]) + 8} y={labelY} dy="0.32em" style={{ fill: 'var(--ink)' }}>{s.name}</text>}
            </g>
          ))}
          {now != null && now < domain[1] && (
            <line x1={x(now)} x2={x(now)} y1={0} y2={innerH} stroke="var(--axis)" />
          )}
          {hover != null && (
            <g>
              <line x1={x(hover)} x2={x(hover)} y1={0} y2={innerH} stroke="var(--ink-2)" />
              {visible.map((s) => {
                const v = valueAt(s, hover)
                return v == null ? null : <circle key={s.name} cx={x(hover)} cy={y(v)} r={4} fill={s.color} stroke="var(--surface)" strokeWidth={2} />
              })}
            </g>
          )}
        </g>
      </svg>
      {hover != null && (
        <div className="tooltip" style={{ left: Math.min(MARGIN.left + x(hover) + 12, width - 180), top: 8 }}>
          <div className="muted">{minuteLabel(hover)}</div>
          {visible.map((s) => {
            const v = valueAt(s, hover)
            return (
              <div className="row" key={s.name}>
                <span className="swatch" style={{ background: s.color }} />
                {s.name}: <strong className="num">{v == null ? 'no reading' : s.format(v)}</strong>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
