import { useEffect, useState } from 'react'
import { demo, live, type TrendFile } from '../data/api'
import { formatMinutes, formatPercent } from '../format'

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
const PRODUCTS = [
  { code: 'TABLETS', label: 'Oncology tablets, 15 to 25 °C' },
  { code: 'INSULIN', label: 'Insulin, 2 to 8 °C' },
  { code: 'VACCINE', label: 'Influenza vaccine, 2 to 8 °C' },
  { code: 'FROZEN_VACCINE', label: 'Frozen vaccine, −25 to −15 °C' },
]
/** What each product can travel in. A blanket is offered for refrigerated products too, to show why they don't. */
const CONTAINERS: Record<string, { code: string; label: string }[]> = {
  refrigerated: [
    { code: 'BOX_24', label: 'Passive box, 24 hours' },
    { code: 'BOX_48', label: 'Passive box, 48 hours' },
    { code: 'BOX_96', label: 'Passive box, 96 hours' },
    { code: 'ACTIVE', label: 'Active container, 5 °C' },
    { code: 'BLANKET', label: 'Thermal blanket' },
  ],
  TABLETS: [{ code: 'BLANKET', label: 'Thermal blanket' }],
  FROZEN_VACCINE: [{ code: 'FROZEN_BOX', label: 'Frozen box, 72 hours' }],
}

/** Sequential blue, light to dark, for one magnitude. */
const RAMP = ['#cce3fd', '#9dc8f7', '#6aabf1', '#338ced', '#2370cd', '#1757ac', '#0e3d7e']
const shade = (share: number) => RAMP[Math.min(RAMP.length - 1, Math.floor(share * RAMP.length))]

export function Trends({ isLive }: { isLive: boolean }) {
  const [data, setData] = useState<TrendFile | null>(null)
  const [failed, setFailed] = useState(false)
  const [product, setProduct] = useState('TABLETS')
  const [container, setContainer] = useState('BLANKET')
  const [hour, setHour] = useState(15)
  const [measure, setMeasure] = useState<'excursion' | 'late'>('excursion')
  const [table, setTable] = useState(false)
  const [hover, setHover] = useState<string | null>(null)
  const containers = CONTAINERS[product] ?? CONTAINERS.refrigerated
  const chosen = containers.some((c) => c.code === container) ? container : containers[0].code
  // A recording holds every choice; a live server is asked for each one as it is chosen.
  useEffect(() => {
    let current = true
    const load = isLive ? live.trends(product, chosen, hour) : demo.trends()
    load.then((d) => { if (current) { setData(d); setFailed(false) } },
      () => { if (current) { setData(null); setFailed(true) } })
    return () => { current = false }
  }, [isLive, product, chosen, hour])
  const cells = data?.cells[`${product}|${chosen}|${hour}`]
  const context = data?.context[String(hour)]

  return (
    <div className="stack">
      <div className="card">
        <h2>When and where is it risky to send medicine?</h2>
        <p className="muted" style={{ maxWidth: 780 }}>
          Each square plays out a departure 400 times, with the weather and delays that were usual at that airport, month
          and hour in 2024: out to the ramp, into the hold, any delay, and two hours of flight, with the box packed as rated.
          It shows the chance the product leaves its range on the way out. Hours are local to the airport. Insulated boxes and
          active containers almost never leave their range on the way out: at worst 0.3% of the time, for a 24-hour box leaving
          Charlotte on a July evening. The risk is in what travels under a thermal blanket, which is why this opens on
          room-temperature tablets.
        </p>
        <div className="controls" style={{ marginBottom: 0 }}>
          <select value={product} onChange={(e) => { setProduct(e.target.value); setContainer((CONTAINERS[e.target.value] ?? CONTAINERS.refrigerated)[0].code) }} aria-label="Product">
            {PRODUCTS.map((p) => <option key={p.code} value={p.code}>{p.label}</option>)}
          </select>
          <select value={chosen} onChange={(e) => setContainer(e.target.value)} aria-label="Container">
            {containers.map((c) => <option key={c.code} value={c.code}>{c.label}</option>)}
          </select>
          <div className="segmented" role="group" aria-label="Departure hour">
            {(data?.hours ?? [6, 10, 15, 20]).map((h) => <button key={h} aria-pressed={hour === h} onClick={() => setHour(h)}>{String(h).padStart(2, '0')}:00</button>)}
          </div>
          <div className="segmented" role="group" aria-label="Measure">
            <button aria-pressed={measure === 'excursion'} onClick={() => setMeasure('excursion')}>Leaves its range</button>
            <button aria-pressed={measure === 'late'} onClick={() => setMeasure('late')}>Flight an hour late</button>
          </div>
          <div className="spacer" />
          <div className="segmented" role="group" aria-label="View">
            <button aria-pressed={!table} onClick={() => setTable(false)}>Chart</button>
            <button aria-pressed={table} onClick={() => setTable(true)}>Table</button>
          </div>
        </div>
      </div>
      <div className="card">
        {!data || !cells || !context ? (
          <p className="muted">
            {isLive ? (failed ? "The server couldn't work out the trends." : 'Working out the trends…') : "The trends haven't been recorded yet."}
          </p>
        ) : (
          <>
            <div className="card-head">
              <h3>{measure === 'excursion' ? 'Chance of leaving the range, by airport and month' : 'Chance the flight leaves an hour or more late'}</h3>
              <div className="spacer" />
              <span className="small muted">0%</span><span className="gradient" /><span className="small muted">100%</span>
            </div>
            <div className="table-wrap" style={{ maxHeight: 'none' }}>
              <table className={table ? '' : 'heatmap'}>
                <thead><tr><th>Airport</th>{MONTHS.map((m) => <th key={m}>{m}</th>)}</tr></thead>
                <tbody>
                  {data.airports.map((airport, a) => (
                    <tr key={airport} style={{ cursor: 'default' }}>
                      <td className="small">{airport}</td>
                      {MONTHS.map((month, m) => {
                        const i = a * 12 + m
                        const [chance, minutes] = cells[i]
                        const [late, air] = context[i]
                        const share = measure === 'excursion' ? chance : late
                        const id = `${airport}-${m}`
                        const tip = `${airport} in ${month} at ${String(hour).padStart(2, '0')}:00: ${formatPercent(chance)} chance of leaving the range, typically ${formatMinutes(minutes)} out. ${formatPercent(late)} of flights an hour late. Air ${air.toFixed(0)} °C on average.`
                        return table ? (
                          <td key={m} className="num small">{formatPercent(share)}</td>
                        ) : (
                          <td key={m} onMouseEnter={() => setHover(id)} onMouseLeave={() => setHover(null)} title={tip}>
                            <div className="cell" style={{ background: shade(share), outline: hover === id ? '2px solid var(--ink)' : 'none' }} aria-label={tip} />
                          </td>
                        )
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}
      </div>
    </div>
  )
}
