import { Snowflake } from 'lucide-react'
import { useEffect, useState } from 'react'
import { demo, live } from './data/api'
import type { Airport, DemoEntry } from './data/types'
import { About } from './pages/About'
import { Compare } from './pages/Compare'
import { Operations } from './pages/Operations'
import { Trends } from './pages/Trends'

type Page = 'operations' | 'compare' | 'trends' | 'about'
const PAGES: { id: Page; label: string }[] = [
  { id: 'operations', label: 'Operations' },
  { id: 'compare', label: 'With and without' },
  { id: 'trends', label: 'Trends' },
  { id: 'about', label: 'How it works' },
]

/** The demo site has no server and plays recordings. Served by a server, the dashboard shows its runs live. */
const HAS_SERVER = import.meta.env.VITE_DEMO !== 'true'

function pageFromHash(): Page {
  const id = window.location.hash.slice(1)
  return PAGES.some((p) => p.id === id) ? (id as Page) : 'operations'
}

export function App() {
  const [page, setPage] = useState<Page>(pageFromHash)
  const [isLive, setLive] = useState(() => HAS_SERVER && new URLSearchParams(window.location.search).has('live'))
  const [serverUp, setServerUp] = useState(false)
  const [index, setIndex] = useState<DemoEntry[]>([])
  const [airports, setAirports] = useState<Airport[]>([])

  useEffect(() => {
    const onHash = () => setPage(pageFromHash())
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  useEffect(() => {
    demo.index().then(setIndex, () => setIndex([]))
    demo.airports().then(setAirports, () => live.airports().then(setAirports, () => undefined))
    if (HAS_SERVER) live.status().then(() => setServerUp(true), () => setServerUp(false))
  }, [])

  return (
    <div className="app">
      <header className="header">
        <div className="brand">
          <Snowflake size={22} aria-hidden />
          <h1>ThermaRoute</h1>
        </div>
        <nav className="tabs" aria-label="Pages">
          {PAGES.map((p) => (
            <a key={p.id} href={`#${p.id}`} className="tab" aria-selected={page === p.id} style={{ textDecoration: 'none' }}>{p.label}</a>
          ))}
        </nav>
        <div className="spacer" />
        {serverUp && (
          <div className="segmented" role="group" aria-label="Source">
            <button aria-pressed={!isLive} onClick={() => setLive(false)}>Recorded days</button>
            <button aria-pressed={isLive} onClick={() => setLive(true)}>Live server</button>
          </div>
        )}
      </header>
      {page === 'operations' && <Operations isLive={isLive} index={index} airports={airports} />}
      {page === 'compare' && <Compare index={index} />}
      {page === 'trends' && <Trends isLive={isLive} />}
      {page === 'about' && <About isLive={isLive} />}
      <footer className="footer">
        <span>Cold-chain monitoring for medicine shipped by air. Flights and weather are real 2024 records; shipments are simulated.</span>
        <a href="https://github.com/gadatiaamaan/ThermaRoute">Source on GitHub</a>
      </footer>
    </div>
  )
}
