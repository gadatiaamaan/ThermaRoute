import { useEffect, useState } from 'react'
import { demo, live, type ModelInfo } from '../data/api'
import { formatPercent } from '../format'

interface Threshold {
  minutes: number
  actualShare: number
  planningSkill: number
  sameDaySkill: number
  calibration: { planning: Bin[]; sameDay: Bin[] }
}
interface Bin { flights: number; predicted: number; actual: number }

export function About({ isLive }: { isLive: boolean }) {
  const [model, setModel] = useState<ModelInfo | null>(null)
  useEffect(() => { (isLive ? live.model() : demo.model()).then(setModel, () => setModel(null)) }, [isLive])
  const evaluation = model?.evaluation as undefined | {
    heldOutFlights: number; method: string; thresholds: Threshold[]
    planningShareAtOrBelow90thPercentile: number; sameDayShareAtOrBelow90thPercentile: number
  }
  return (
    <div className="card prose">
      <h2 style={{ marginTop: 0 }}>What ThermaRoute does</h2>
      <p>
        Insulin, vaccines and many other medicines must stay within a temperature range all the way from the factory to the
        pharmacy. On an airport ramp in July, or in a January wind, a shipment can leave its range in minutes, and a delayed or
        cancelled flight leaves it waiting where nobody planned. Each excursion costs money, and a ruined shipment can mean
        patients going without.
      </p>
      <p>
        ThermaRoute watches every shipment's tracker as the readings arrive, forecasts each shipment's chance of being ruined
        before it is delivered, and when that chance is high, works out what would lower it: holding the shipment in a cool
        room until just before loading, or moving it to other flights. It raises alerts to the people who can act, passes them
        up the chain if nobody answers, keeps a tamper-evident record of everything, and writes the deviation report quality
        teams need.
      </p>

      <h2>How the demo works</h2>
      <p>
        The demo replays real days of 2024, using every flight's real times between 17 US airports from the Bureau of
        Transportation Statistics, and each airport's hourly weather. On 19 July, CrowdStrike's faulty update grounded
        airlines in the middle of a heat wave. On 16 January, an Arctic blast froze the Midwest. 16 October was a calm day.
      </p>
      <p>
        A simulator moves 150 made-up shipments of medicine through those days, minute by minute: cool rooms, ramps, holds and
        flights, following each container's temperature with a heat model of its insulation and cold packs. ThermaRoute never
        sees that truth. Like a real system, it learns only from tracker readings, some of them late or repeated, and from what
        the airline reports. Its forecasts never know how a flight turned out before it happens.
      </p>

      <h2>How it is built</h2>
      <ul>
        <li>Trackers and the airline send messages to <strong>Kafka</strong>. A <strong>Kafka Streams</strong> application spots
          excursions, gaps and repeats as readings arrive, with exactly-once processing.</li>
        <li>Readings and forecasts are kept in <strong>TimescaleDB</strong>. Every event goes into a shipment's audit trail,
          where each entry includes the hash of the one before, so any later change shows.</li>
        <li>The forecasts play out the rest of each trip hundreds of times, drawing delays from models built from a million
          2024 flights, and weather from the forecast with its usual error.</li>
        <li>Two copies of the <strong>Spring Boot</strong> server share the work. One, chosen with a database lock, runs the
          simulation and forecasts; if it stops, the other takes over in seconds.</li>
        <li>Deviation reports are written by a template, or by Gemini when a key is set, and every number, time, flight and
          airport in a report is checked against the facts before it is used.</li>
      </ul>

      {evaluation && (
        <>
          <h2>How good are the delay forecasts?</h2>
          <p>
            {evaluation.method} That is {evaluation.heldOutFlights.toLocaleString('en-US')} flights. Skill is how much better the
            forecast is than always guessing the overall share of late flights, measured with the Brier score: 0% is no better.
          </p>
          <table style={{ maxWidth: 640 }}>
            <thead><tr><th>Late by</th><th>Share of flights</th><th>Skill when booking</th><th>Skill on the day</th></tr></thead>
            <tbody>
              {evaluation.thresholds.map((t) => (
                <tr key={t.minutes} style={{ cursor: 'default' }}>
                  <td>{t.minutes} min or more</td>
                  <td className="num">{formatPercent(t.actualShare)}</td>
                  <td className="num">{(t.planningSkill * 100).toFixed(1)}%</td>
                  <td className="num">{(t.sameDaySkill * 100).toFixed(1)}%</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="muted">
            Delays are hard to predict, and these gains are modest and honest. What matters more for the forecasts is that the
            spread is right: {formatPercent(evaluation.planningShareAtOrBelow90thPercentile)} of held-out flights left no later
            than the planning model's 90th percentile, and {formatPercent(evaluation.sameDayShareAtOrBelow90thPercentile)} for the
            same-day model, against 90% expected. When the model says 30%, about 30% of flights are that late; see the
            calibration in the repository's docs.
          </p>
        </>
      )}

      <h2>What is made up</h2>
      <p>
        The flights and weather are real. The shipments, shippers, values and product limits are illustrative, not any real
        product's labelling. The heat model is a simplified one, tuned to behave like real containers, not measured from them.
      </p>
    </div>
  )
}
