import { Pause, Play, RotateCcw } from 'lucide-react'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { AlertList } from '../components/AlertList'
import { MapLegend, RouteMap } from '../components/RouteMap'
import { ShipmentPanel } from '../components/ShipmentPanel'
import { ShipmentTable } from '../components/ShipmentTable'
import { demo, live } from '../data/api'
import { Replay, lastMinute, timeAt, totals } from '../data/replay'
import type { Airport, DemoEntry, Recording } from '../data/types'
import { formatMoney, formatTime } from '../format'

const SPEEDS = [10, 30, 90]

export function Operations({ isLive, index, airports }: { isLive: boolean; index: DemoEntry[]; airports: Airport[] }) {
  // A link can open a day, a policy, a moment and a shipment: ?day=2024-07-19&policy=watch&at=600&shipment=R1-053
  const [link] = useState(() => new URLSearchParams(window.location.search))
  const [chosenDay, setScenario] = useState<string | null>(() => link.get('day'))
  // The list of days arrives after the page first draws, so the day is worked out from it each time.
  const scenario = (index.find((e) => e.scenario.id === chosenDay) ?? index[0])?.scenario.id ?? ''
  const [policy, setPolicy] = useState<'watch' | 'act'>(() => (link.get('policy') === 'watch' ? 'watch' : 'act'))
  const [startAt, setStartAt] = useState<number | null>(() => (link.has('at') ? Math.max(0, Number(link.get('at')) || 0) : null))
  const [recording, setRecording] = useState<Recording | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [minute, setMinute] = useState(0)
  const [playing, setPlaying] = useState(true)
  const [speed, setSpeed] = useState(SPEEDS[1])
  const [selected, setSelected] = useState<string | null>(() => link.get('shipment'))

  // A recording from the site, or the server's current run, fetched again every few seconds.
  useEffect(() => {
    if (isLive) return
    const entry = index.find((e) => e.scenario.id === scenario)
    if (!entry) return
    let cancelled = false
    setRecording(null)
    demo.recording(entry.files[policy]).then((r) => {
      if (cancelled) return
      setRecording(r)
      if (startAt != null) {
        setMinute(Math.min(startAt, lastMinute(r)))
        setPlaying(false)
        setStartAt(null)
      } else {
        setMinute(0)
        setPlaying(true)
      }
    }, (e: Error) => setError(e.message))
    return () => { cancelled = true }
    // startAt applies to the first recording loaded only, so it is left out on purpose.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isLive, index, scenario, policy])

  const refresh = useCallback(async () => {
    try {
      const run = await live.current()
      const r = await live.export(run.id)
      setRecording(r)
      setMinute(lastMinute(r))
      setError(null)
    } catch (e) {
      setError((e as Error).message)
    }
  }, [])

  useEffect(() => {
    if (!isLive) return
    refresh()
    const timer = setInterval(refresh, 5000)
    return () => clearInterval(timer)
  }, [isLive, refresh])

  const replay = useMemo(() => (recording ? new Replay(recording) : null), [recording])
  const end = recording ? lastMinute(recording) : 0

  // Playback: so many simulated minutes for each real second.
  useEffect(() => {
    if (isLive || !playing || !recording) return
    let last = performance.now()
    let frame = requestAnimationFrame(function tick(now) {
      const step = ((now - last) / 1000) * speed
      last = now
      setMinute((m) => {
        const next = Math.min(end, m + step)
        if (next >= end) setPlaying(false)
        return next
      })
      frame = requestAnimationFrame(tick)
    })
    return () => cancelAnimationFrame(frame)
  }, [isLive, playing, recording, speed, end])

  const states = useMemo(() => (replay ? replay.all(minute) : []), [replay, minute])
  const alerts = useMemo(() => (replay ? replay.alertsAt(minute) : []), [replay, minute])
  const t = totals(states)
  const shipment = recording?.shipments.find((s) => s.id === selected)
  const entry = index.find((e) => e.scenario.id === (recording?.run.scenario ?? scenario))

  if (!isLive && index.length === 0) {
    return (
      <div className="notice">
        No recorded days yet. Record some with <code>python3 scripts/record-demo.py</code> while a server is running, or
        choose <strong>Live server</strong> to follow its current run.
      </div>
    )
  }

  return (
    <>
      <div className="controls">
        {!isLive && (
          <>
            <select value={scenario} onChange={(e) => setScenario(e.target.value)} aria-label="Day">
              {index.map((e) => <option key={e.scenario.id} value={e.scenario.id}>{e.scenario.name}, {e.scenario.id}</option>)}
            </select>
            <div className="segmented" role="group" aria-label="Policy">
              <button aria-pressed={policy === 'watch'} onClick={() => setPolicy('watch')} title="ThermaRoute warns; people decide">Warn only</button>
              <button aria-pressed={policy === 'act'} onClick={() => setPolicy('act')} title="ThermaRoute also applies the recommended fix">Warn and act</button>
            </div>
            <button className="button" onClick={() => { if (minute >= end) setMinute(0); setPlaying(!playing) }} aria-label={playing ? 'Pause' : 'Play'}>
              {playing ? <Pause size={15} /> : <Play size={15} />}
            </button>
            <button className="button" onClick={() => { setMinute(0); setPlaying(true) }} aria-label="Start again"><RotateCcw size={15} /></button>
            <div className="segmented" role="group" aria-label="Speed">
              {SPEEDS.map((s) => <button key={s} aria-pressed={speed === s} onClick={() => setSpeed(s)}>{s / 10}×</button>)}
            </div>
          </>
        )}
        {recording && (
          <div className="scrubber">
            <span className="clock">{formatTime(timeAt(recording, minute))}</span>
            {!isLive && (
              <input type="range" min={0} max={end} value={minute} aria-label="Time"
                onChange={(e) => { setMinute(Number(e.target.value)); setPlaying(false) }} />
            )}
            {isLive && <span className="muted">Run {recording.run.id} · {recording.run.scenario} · {recording.run.policy === 'ACT' ? 'warn and act' : 'warn only'} · {recording.run.status.toLowerCase()}</span>}
          </div>
        )}
      </div>
      {!isLive && entry && <p className="muted" style={{ marginTop: 0 }}>{entry.scenario.summary}</p>}
      {error && <div className="notice">{isLive ? `Couldn't reach the server: ${error}. Start one with docker compose up, then start a run.` : error}</div>}

      {replay && recording && (
        <>
          <div className="tiles">
            <Tile label="On the way" value={t.onTheWay} note={`${t.delivered} delivered`} />
            <Tile label="Out of range now" value={t.outOfRange} />
            <Tile label="At risk" value={t.atRisk} note={`${formatMoney(t.valueAtRisk)} of medicine`} />
            <Tile label="Ruined" value={t.ruined} note={`${formatMoney(t.valueLost)} lost`} />
            <Tile label="Open alerts" value={alerts.length} note={`${alerts.filter((a) => !a.acknowledged).length} not acknowledged`} />
          </div>
          <div className="ops">
            <div className="stack">
              <div className="card">
                <div className="card-head"><h2>Where everything is</h2><div className="spacer" /><MapLegend /></div>
                <RouteMap airports={airports} states={states} selected={selected} onSelect={setSelected} />
              </div>
              <div className="card"><ShipmentTable states={states} onSelect={setSelected} /></div>
            </div>
            <div className="card">
              <div className="card-head"><h2>Alerts</h2><span className="muted">{alerts.length} open</span></div>
              <AlertList alerts={alerts} isLive={isLive} onSelect={setSelected} onChange={refresh} />
            </div>
          </div>
          {shipment && <ShipmentPanel replay={replay} shipment={shipment} minute={minute} isLive={isLive} onClose={() => setSelected(null)} />}
        </>
      )}
    </>
  )
}

function Tile({ label, value, note }: { label: string; value: number; note?: string }) {
  return (
    <div className="card tile">
      <div className="label">{label}</div>
      <div className="value">{value.toLocaleString('en-US')}</div>
      {note && <div className="note">{note}</div>}
    </div>
  )
}
