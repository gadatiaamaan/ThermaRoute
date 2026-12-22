import { geoAlbersUsa, geoInterpolate, geoPath } from 'd3-geo'
import { useMemo, useState } from 'react'
import { feature, mesh } from 'topojson-client'
import type { GeometryCollection, Topology } from 'topojson-specification'
import states from 'us-atlas/states-10m.json'
import type { ShipmentAt } from '../data/replay'
import type { Airport } from '../data/types'
import { formatPlace, formatTemperature } from '../format'
import { levels } from './Status'

const WIDTH = 960
const HEIGHT = 560
const projection = geoAlbersUsa().scale(1220).translate([WIDTH / 2, HEIGHT / 2])
const path = geoPath(projection)
const topology = states as unknown as Topology<{ states: GeometryCollection }>
const land = path(feature(topology, topology.objects.states)) ?? ''
const borders = path(mesh(topology, topology.objects.states, (a, b) => a !== b)) ?? ''

interface Props {
  airports: Airport[]
  states: ShipmentAt[]
  selected: string | null
  onSelect: (id: string) => void
}

/** Where every shipment is: around its airport on the ground, or along its flight in the air. */
/** Airports close to another one have their label to one side, so the two don't collide. */
const LABEL_SIDE: Record<string, 'left' | 'right' | 'below'> = { EWR: 'left', JFK: 'right', PHL: 'left' }

export function RouteMap({ airports, states: shipments, selected, onSelect }: Props) {
  const [hover, setHover] = useState<{ s: ShipmentAt; x: number; y: number } | null>(null)
  const at = useMemo(() => new Map(airports.map((a) => [a.code, projection([a.longitude, a.latitude])])), [airports])
  const byCode = useMemo(() => new Map(airports.map((a) => [a.code, a])), [airports])

  const placed = useMemo(() => {
    const crowd = new Map<string, number>()
    const out: { s: ShipmentAt; x: number; y: number; route?: string }[] = []
    for (const s of shipments) {
      if (s.waiting) continue
      if (s.flight) {
        const from = byCode.get(s.flight.from)
        const to = byCode.get(s.flight.to)
        if (!from || !to) continue
        const point = geoInterpolate([from.longitude, from.latitude], [to.longitude, to.latitude])(s.flight.progress)
        const xy = projection(point)
        if (!xy) continue
        const route = path({ type: 'LineString', coordinates: [[from.longitude, from.latitude], [to.longitude, to.latitude]] }) ?? undefined
        out.push({ s, x: xy[0], y: xy[1], route })
      } else if (s.airport && at.get(s.airport)) {
        // Shipments at one airport sit in rings around it, so each can be seen and hovered.
        const [ax, ay] = at.get(s.airport)!
        const n = crowd.get(s.airport) ?? 0
        crowd.set(s.airport, n + 1)
        const ring = Math.floor(n / 10)
        const angle = ((n % 10) / 10) * Math.PI * 2 + ring * 0.3
        const radius = 13 + ring * 9
        out.push({ s, x: ax + Math.cos(angle) * radius, y: ay + Math.sin(angle) * radius })
      }
    }
    // Ruined and critical shipments draw last, on top.
    const order = { DELIVERED: 0, OK: 1, WATCH: 2, AT_RISK: 3, CRITICAL: 4, RUINED: 5 }
    return out.sort((a, b) => order[a.s.level] - order[b.s.level])
  }, [shipments, at, byCode])

  const crowdAt = useMemo(() => {
    const counts = new Map<string, number>()
    for (const p of placed) if (!p.route && p.s.airport) counts.set(p.s.airport, (counts.get(p.s.airport) ?? 0) + 1)
    return counts
  }, [placed])

  return (
    <div className="map chart">
      <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} role="img" aria-label="Map of shipments by risk">
        <path className="land" d={land} />
        <path d={borders} fill="none" stroke="var(--land-edge)" strokeWidth={0.6} />
        {placed.filter((p) => p.route).map((p) => (
          <path key={`r-${p.s.shipment.id}`} className="route" d={p.route} />
        ))}
        {airports.map((a) => {
          const xy = at.get(a.code)
          if (!xy) return null
          return (
            <circle key={a.code} cx={xy[0]} cy={xy[1]} r={3} fill="var(--ink-2)" />
          )
        })}
        {placed.map((p) => {
          const { color } = levels[p.s.level]
          const isSelected = p.s.shipment.id === selected
          return (
            <g key={p.s.shipment.id} style={{ cursor: 'pointer' }}
              onMouseEnter={() => setHover(p)} onMouseLeave={() => setHover(null)} onClick={() => onSelect(p.s.shipment.id)}>
              <circle cx={p.x} cy={p.y} r={10} fill="transparent" />
              <circle cx={p.x} cy={p.y} r={isSelected ? 7 : 4.5} fill={color} stroke={isSelected ? 'var(--ink)' : 'var(--surface)'} strokeWidth={2} />
              {p.s.level === 'RUINED' && <path d={`M${p.x - 2.5},${p.y - 2.5}L${p.x + 2.5},${p.y + 2.5}M${p.x + 2.5},${p.y - 2.5}L${p.x - 2.5},${p.y + 2.5}`} stroke="#fff" strokeWidth={1.5} />}
            </g>
          )
        })}
        {airports.map((a) => {
          const xy = at.get(a.code)
          if (!xy) return null
          // Labels go outside the rings of shipments, drawn last with a halo so nothing covers them.
          const waiting = crowdAt.get(a.code) ?? 0
          const outer = waiting === 0 ? 6 : 13 + Math.floor((waiting - 1) / 10) * 9 + 6
          const side = LABEL_SIDE[a.code] ?? 'below'
          const x = side === 'left' ? xy[0] - outer - 2 : side === 'right' ? xy[0] + outer + 2 : xy[0]
          const y = side === 'below' ? xy[1] + outer + 10 : xy[1] + 4
          const anchor = side === 'left' ? 'end' : side === 'right' ? 'start' : 'middle'
          return <text key={`l-${a.code}`} className="airport-label" x={x} y={y} textAnchor={anchor}>{a.code}</text>
        })}
      </svg>
      {hover && (
        <div className="tooltip" style={{ left: `${(hover.x / WIDTH) * 100}%`, top: `${(hover.y / HEIGHT) * 100}%`, transform: 'translate(12px, -50%)' }}>
          <strong>{hover.s.shipment.id}</strong> {hover.s.shipment.productName}
          <div className="muted">
            {hover.s.shipment.origin} → {hover.s.shipment.destination} · {hover.s.flight ? `on ${hover.s.flight.label}` : formatPlace(hover.s.place)}
          </div>
          <div>{formatTemperature(hover.s.temperature)} <span className="muted">(range {hover.s.shipment.range})</span></div>
          <div>{levels[hover.s.level].label}{hover.s.chance != null && hover.s.level !== 'DELIVERED' && hover.s.level !== 'RUINED' ? `, ${Math.round(hover.s.chance * 100)}% chance of ruin` : ''}</div>
        </div>
      )}
    </div>
  )
}

export function MapLegend() {
  return (
    <div className="legend">
      {(['OK', 'WATCH', 'AT_RISK', 'CRITICAL', 'RUINED', 'DELIVERED'] as const).map((level) => {
        const { label, color, Icon } = levels[level]
        return (
          <span key={level}>
            <Icon size={13} color={color} aria-hidden /> {label}
          </span>
        )
      })}
    </div>
  )
}
