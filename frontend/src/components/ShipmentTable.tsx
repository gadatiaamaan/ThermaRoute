import { useMemo, useState } from 'react'
import type { ShipmentAt } from '../data/replay'
import { formatMinutes, formatMoney, formatPlace, formatTemperature } from '../format'
import { Status } from './Status'

type Key = 'id' | 'risk' | 'temperature' | 'out' | 'value'
const riskOrder = { RUINED: 6, CRITICAL: 5, AT_RISK: 4, WATCH: 3, OK: 2, DELIVERED: 1 }

export function ShipmentTable({ states, onSelect }: { states: ShipmentAt[]; onSelect: (id: string) => void }) {
  const [sort, setSort] = useState<Key>('risk')
  const [filter, setFilter] = useState<'all' | 'risk' | 'moving'>('all')
  const rows = useMemo(() => {
    const visible = states.filter((s) => !s.waiting)
      .filter((s) => filter === 'all' || (filter === 'moving' ? !s.delivered : ['AT_RISK', 'CRITICAL', 'RUINED'].includes(s.level)))
    const value = (s: ShipmentAt): number | string => {
      switch (sort) {
        case 'id': return s.shipment.number
        case 'risk': return -(riskOrder[s.level] * 10 + (s.chance ?? 0))
        case 'temperature': return -(s.temperature ?? -99)
        case 'out': return -s.minutesOut
        case 'value': return -s.shipment.valueUsd
      }
    }
    return visible.sort((a, b) => (value(a) < value(b) ? -1 : value(a) > value(b) ? 1 : 0))
  }, [states, sort, filter])
  const head = (key: Key, label: string) => (
    <th aria-sort={sort === key ? 'descending' : 'none'}><button onClick={() => setSort(key)}>{label}{sort === key ? ' ↓' : ''}</button></th>
  )
  return (
    <>
      <div className="card-head">
        <h2>Shipments</h2>
        <span className="muted">{rows.length} shown</span>
        <div className="spacer" />
        <div className="segmented" role="group" aria-label="Show">
          {(['all', 'moving', 'risk'] as const).map((f) => (
            <button key={f} aria-pressed={filter === f} onClick={() => setFilter(f)}>{f === 'all' ? 'All' : f === 'moving' ? 'On the way' : 'At risk or ruined'}</button>
          ))}
        </div>
      </div>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>{head('id', 'Shipment')}<th>Product</th><th>Route</th><th>Where</th>{head('temperature', 'Inside')}{head('out', 'Out of range')}{head('risk', 'Risk')}{head('value', 'Value')}</tr>
          </thead>
          <tbody>
            {rows.map((s) => (
              <tr key={s.shipment.id} onClick={() => onSelect(s.shipment.id)}>
                <td>{s.shipment.id}</td>
                <td>{s.shipment.productName} <span className="muted small">{s.shipment.range}</span></td>
                <td>{s.shipment.origin} → {s.shipment.destination}</td>
                <td>{s.flight ? s.flight.label : `${formatPlace(s.place)}${s.airport && !s.delivered ? `, ${s.airport}` : ''}`}</td>
                <td className="num">{formatTemperature(s.temperature)}</td>
                <td className="num">{s.minutesOut > 0 ? formatMinutes(s.minutesOut) : '–'}</td>
                <td><Status level={s.level} chance={s.chance} /></td>
                <td className="num">{formatMoney(s.shipment.valueUsd)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  )
}
