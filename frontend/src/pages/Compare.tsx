import { useState } from 'react'
import type { DemoEntry, RunSummary } from '../data/types'
import { formatMinutes, formatMoney } from '../format'

const measures: { key: keyof RunSummary; label: string; format: (v: number) => string }[] = [
  { key: 'ruined', label: 'Shipments ruined', format: (v) => v.toLocaleString('en-US') },
  { key: 'valueLostUsd', label: 'Value of medicine lost', format: formatMoney },
  { key: 'withExcursion', label: 'Shipments that left their range', format: (v) => v.toLocaleString('en-US') },
  { key: 'minutesOut', label: 'Time out of range, all shipments', format: (v) => formatMinutes(v) },
]

const policies = [
  { key: 'watch' as const, label: 'Warn only', color: 'var(--series-2)' },
  { key: 'act' as const, label: 'Warn and act', color: 'var(--series-1)' },
]

/** The same shipments on the same days, played once with ThermaRoute only warning, and once also acting. */
export function Compare({ index }: { index: DemoEntry[] }) {
  const [table, setTable] = useState(false)
  if (index.length === 0) return <p className="muted">No recorded runs yet.</p>
  const total = (policy: 'watch' | 'act', key: keyof RunSummary) => index.reduce((sum, e) => sum + Number(e[policy][key]), 0)
  const saved = total('watch', 'ruined') - total('act', 'ruined')
  const value = total('watch', 'valueLostUsd') - total('act', 'valueLostUsd')
  return (
    <div className="stack">
      <div className="card">
        <h2>With and without ThermaRoute acting</h2>
        <p className="muted" style={{ maxWidth: 760 }}>
          Each day was played twice with the same {index[0].watch.shipments} shipments, the same flights, the same weather and the
          same random draws. With <strong>warn only</strong>, ThermaRoute raises alerts and forecasts but nobody acts on them. With{' '}
          <strong>warn and act</strong>, its duty rules apply the recommended fix as soon as a shipment's chance of ruin passes 20%,
          when the fix lowers that chance by at least 10 points and by at least a quarter, at most twice for each shipment.
        </p>
        <div className="tiles" style={{ marginBottom: 0 }}>
          <div className="card tile"><div className="label">Shipments saved, all days</div><div className="value">{saved}</div>
            <div className="note">{total('watch', 'ruined')} ruined warning only, {total('act', 'ruined')} acting</div></div>
          <div className="card tile"><div className="label">Medicine saved, all days</div><div className="value">{formatMoney(Math.max(0, value))}</div>
            <div className="note">by value at the shipper's price</div></div>
          <div className="card tile"><div className="label">Fixes applied</div><div className="value">{total('act', 'fixesApplied')}</div>
            <div className="note">holds and rebookings, all days</div></div>
        </div>
      </div>
      <div className="card">
        <div className="card-head">
          <h2>By day</h2>
          <div className="legend">{policies.map((p) => <span key={p.key}><span className="swatch" style={{ background: p.color, borderRadius: 2 }} />{p.label}</span>)}</div>
          <div className="spacer" />
          <div className="segmented" role="group" aria-label="View">
            <button aria-pressed={!table} onClick={() => setTable(false)}>Chart</button>
            <button aria-pressed={table} onClick={() => setTable(true)}>Table</button>
          </div>
        </div>
        {table ? (
          <table>
            <thead><tr><th>Day</th><th>Policy</th>{measures.map((m) => <th key={m.key}>{m.label}</th>)}<th>Delivered late</th><th>Fixes applied</th></tr></thead>
            <tbody>
              {index.flatMap((e) => policies.map((p) => (
                <tr key={e.scenario.id + p.key} style={{ cursor: 'default' }}>
                  <td>{e.scenario.name}</td><td>{p.label}</td>
                  {measures.map((m) => <td key={m.key} className="num">{m.format(Number(e[p.key][m.key]))}</td>)}
                  <td className="num">{e[p.key].deliveredLate}</td><td className="num">{e[p.key].fixesApplied}</td>
                </tr>
              )))}
            </tbody>
          </table>
        ) : (
          <div className="compare">
            {measures.map((m) => <PairedBars key={m.key} index={index} measure={m} />)}
          </div>
        )}
      </div>
    </div>
  )
}

function PairedBars({ index, measure }: { index: DemoEntry[]; measure: (typeof measures)[number] }) {
  const [hover, setHover] = useState<string | null>(null)
  const max = Math.max(1, ...index.flatMap((e) => policies.map((p) => Number(e[p.key][measure.key]))))
  return (
    <div>
      <h3 style={{ marginBottom: 8 }}>{measure.label}</h3>
      {index.map((e) => (
        <div key={e.scenario.id} style={{ marginBottom: 10 }}>
          <div className="small muted">{e.scenario.name}</div>
          {policies.map((p) => {
            const value = Number(e[p.key][measure.key])
            const id = `${e.scenario.id}-${p.key}`
            return (
              <div key={p.key} style={{ display: 'flex', alignItems: 'center', gap: 8, height: 18, marginTop: 2 }}
                onMouseEnter={() => setHover(id)} onMouseLeave={() => setHover(null)}
                title={`${e.scenario.name}, ${p.label.toLowerCase()}: ${measure.format(value)}`}>
                <div style={{ flex: 1, position: 'relative', height: 14 }}>
                  <div style={{ width: `${(value / max) * 100}%`, minWidth: value > 0 ? 3 : 0, height: 14, background: p.color,
                    borderRadius: '0 4px 4px 0', opacity: hover && hover !== id ? 0.6 : 1 }} />
                </div>
                <span className="num small" style={{ width: 84 }}>{measure.format(value)}</span>
              </div>
            )
          })}
        </div>
      ))}
    </div>
  )
}
