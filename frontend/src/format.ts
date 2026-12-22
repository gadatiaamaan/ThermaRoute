const time = new Intl.DateTimeFormat('en-US', { timeZone: 'UTC', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
const clock = new Intl.DateTimeFormat('en-US', { timeZone: 'UTC', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })

/** Times are shown in UTC everywhere, as in the reports, so every airport reads them the same way. */
export function formatTime(value: Date | string | number | null | undefined): string {
  if (value == null) return '–'
  return `${time.format(new Date(value))} UTC`
}

export function formatClock(value: Date | string | number): string {
  return clock.format(new Date(value))
}

export function formatMoney(usd: number): string {
  if (usd >= 1_000_000) return `$${(usd / 1_000_000).toFixed(usd >= 10_000_000 ? 0 : 1)}M`
  if (usd >= 10_000) return `$${Math.round(usd / 1000)}K`
  return `$${usd.toLocaleString('en-US')}`
}

export function formatPercent(share: number | null | undefined): string {
  if (share == null) return '–'
  if (share > 0 && share < 0.01) return '<1%'
  return `${Math.round(share * 100)}%`
}

export function formatMinutes(minutes: number): string {
  if (minutes < 60) return `${Math.round(minutes)} min`
  const h = Math.floor(minutes / 60)
  const m = Math.round(minutes % 60)
  return m ? `${h} h ${m} min` : `${h} h`
}

export function formatTemperature(celsius: number | null | undefined): string {
  return celsius == null ? '–' : `${celsius.toFixed(1)} °C`
}

const words: Record<string, string> = {
  COOL_ROOM: 'Cool room', WAREHOUSE: 'Warehouse', RAMP: 'On the ramp', AIRCRAFT_GROUND: 'In the hold, on the ground',
  IN_FLIGHT: 'In flight', DELIVERED: 'Delivered', NOT_YET: 'Not yet handed over',
}

export function formatPlace(place: string): string {
  return words[place] ?? place.toLowerCase().replace(/_/g, ' ')
}

const phrases: Record<string, string> = {
  COOL_ROOM: 'in a cool room', WAREHOUSE: 'in a warehouse', RAMP: 'on the ramp', AIRCRAFT_GROUND: 'in a plane on the ground',
  DELIVERED: 'delivered',
}

/** Where a shipment is, as said in a sentence: "on the ramp at ORD", or in flight "on the flight from RDU". */
export function placePhrase(place: string, airport?: string | null): string {
  if (place === 'IN_FLIGHT') return airport ? `on the flight from ${airport}` : 'in flight'
  const said = phrases[place] ?? place.toLowerCase().replace(/_/g, ' ')
  return airport ? `${said} at ${airport}` : said
}

export function sentence(kind: string): string {
  const text = kind.toLowerCase().replace(/_/g, ' ')
  return text.charAt(0).toUpperCase() + text.slice(1)
}
