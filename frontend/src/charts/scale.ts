/** A linear scale from a domain to a range. */
export function linear([d0, d1]: [number, number], [r0, r1]: [number, number]) {
  const span = d1 - d0 || 1
  return (value: number) => r0 + ((value - d0) / span) * (r1 - r0)
}

/** Round tick values that cover a domain, about `count` of them. */
export function ticks([lo, hi]: [number, number], count = 5): number[] {
  const span = hi - lo
  if (span <= 0) return [lo]
  const raw = span / count
  const power = 10 ** Math.floor(Math.log10(raw))
  const step = [1, 2, 2.5, 5, 10].map((m) => m * power).find((s) => s >= raw) ?? raw
  const out: number[] = []
  for (let v = Math.ceil(lo / step) * step; v <= hi + step * 1e-9; v += step) out.push(Math.round(v * 1e6) / 1e6)
  return out
}

/** Expands a domain outward to round numbers. */
export function nice([lo, hi]: [number, number], count = 5): [number, number] {
  const t = ticks([lo, hi], count)
  if (t.length < 2) return [lo - 1, hi + 1]
  const step = t[1] - t[0]
  return [Math.floor(lo / step) * step, Math.ceil(hi / step) * step]
}
