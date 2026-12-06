import { useEffect, useMemo, useState } from 'react'
import { Activity, AlertTriangle, ArrowRight, ArrowUpDown, Clock3, DollarSign, Search } from 'lucide-react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import './App.css'

const number = new Intl.NumberFormat('en-US')
const dollars = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' })
const percent = new Intl.NumberFormat('en-US', { style: 'percent', maximumFractionDigits: 2 })
const money = value => dollars.format(value)
const rate = value => value == null ? '—' : percent.format(value)
const latency = value => value == null ? '—' : `${number.format(Math.round(value))} ms`
const emptyFilters = { service: '', from: '', to: '', search: '' }
const columns = [
  ['date', 'Date'], ['service', 'Service'], ['region', 'Region'], ['requests', 'Requests'],
  ['errors', 'Errors'], ['p95_ms', 'Daily p95'], ['cost_usd', 'Cost'],
]

async function load(endpoint, signal) {
  const response = await fetch(`/api/${endpoint}`, { signal })
  if (!response.ok) throw new Error(`Request failed (${response.status}).`)
  return response.json()
}

function dailyTrend(rows) {
  const days = new Map()
  for (const row of rows) {
    const day = days.get(row.date) ?? { date: row.date, errors: 0, requests: 0, latency: 0, samples: 0 }
    day.errors += row.errors
    day.requests += row.requests
    if (row.p95_ms != null) {
      day.latency += row.p95_ms
      day.samples++
    }
    days.set(row.date, day)
  }
  const dates = [...days.keys()].sort()
  if (!dates.length) return []
  const end = dates.at(-1)
  const cursor = new Date(dates[0])
  const trend = []
  while (cursor.toISOString().slice(0, 10) <= end) {
    const date = cursor.toISOString().slice(0, 10)
    const day = days.get(date)
    trend.push({
      date,
      errorRate: day?.requests ? day.errors / day.requests : null,
      p95: day?.samples ? day.latency / day.samples : null,
    })
    cursor.setUTCDate(cursor.getUTCDate() + 1)
  }
  return trend
}

function Trend({ title, data, metric, format, color }) {
  return <section className="panel chart">
    <h2>{title}</h2>
    <ResponsiveContainer width="100%" height={210}>
      <LineChart data={data} margin={{ top: 12, right: 16, bottom: 0, left: 4 }}>
        <CartesianGrid vertical={false} stroke="#e7edf5" />
        <XAxis dataKey="date" tickFormatter={date => date.slice(5)} minTickGap={25} tickLine={false} />
        <YAxis width={70} tickFormatter={format} tickLine={false} />
        <Tooltip formatter={value => [format(value), title]} />
        <Line dataKey={metric} stroke={color} strokeWidth={2.5} dot={data.length === 1} />
      </LineChart>
    </ResponsiveContainer>
  </section>
}

function DataQuality({ quality }) {
  return <details className="panel quality">
    <summary>Data quality <span>Source-wide</span></summary>
    <ul>
      <li>{quality.exactDuplicatesRemoved} exact duplicate removed.</li>
      {quality.missingLatency.map(row => <li key={row.date + row.service}>
        {row.date} · {row.service} · Missing latency is preserved and excluded from averages.
      </li>)}
      {quality.negativeCosts.map(row => <li key={row.date + row.service}>
        {row.date} · {row.service} · {money(row.cost_usd)} is included in net cost. It may represent a credit, which is unconfirmed.
      </li>)}
      {quality.unresolvedLabels.map(row => <li key={row.date + row.service}>
        {row.date} · {row.service} · Unresolved service label, retained separately.
      </li>)}
      {quality.missingServiceDays.map(gap => <li key={gap.date + gap.service}>
        {gap.date} · {gap.service} · Missing daily record.
      </li>)}
    </ul>
  </details>
}

export default function App() {
  const [filters, setFilters] = useState(emptyFilters)
  const [catalog, setCatalog] = useState(null)
  const [result, setResult] = useState(null)
  const [error, setError] = useState(null)
  const [retry, setRetry] = useState(0)
  const [sort, setSort] = useState({ key: 'date', ascending: false })
  const query = new URLSearchParams(Object.entries(filters).filter(([, value]) => value)).toString()
  const invalidRange = filters.from && filters.to && filters.from > filters.to

  useEffect(() => {
    const controller = new AbortController()
    load('services', controller.signal).then(setCatalog).catch(error => {
      if (error.name !== 'AbortError') setError({ message: error.message, key: 'catalog' })
    })
    return () => controller.abort()
  }, [retry])

  useEffect(() => {
    if (invalidRange) return
    const controller = new AbortController()
    const timer = setTimeout(() => {
      Promise.all([
        load(`dashboard?${query}`, controller.signal),
        load(`usage?${query}`, controller.signal),
      ]).then(([dashboard, rows]) => setResult({ query, retry, dashboard, rows }))
        .catch(error => {
          if (error.name !== 'AbortError') setError({ message: error.message, key: query })
        })
    }, 180)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [query, retry, invalidRange])

  const visible = !invalidRange && result?.query === query && result.retry === retry ? result : null
  const rows = visible?.rows
  const trend = useMemo(() => dailyTrend(rows ?? []), [rows])
  const sorted = useMemo(() => [...(rows ?? [])].sort((left, right) => {
    const a = left[sort.key]
    const b = right[sort.key]
    if (a == null || b == null) return Number(a == null) - Number(b == null)
    const comparison = typeof a === 'number' ? a - b : a.localeCompare(b)
    return sort.ascending ? comparison : -comparison
  }), [rows, sort])
  const change = event => {
    const { name, value } = event.target
    setError(null)
    setFilters(current => ({ ...current, [name]: value }))
  }
  const drill = service => {
    setError(null)
    setFilters(current => ({ ...current, service, search: '' }))
  }
  const dashboard = visible?.dashboard
  const currentError = error?.key === 'catalog' || error?.key === query ? error : null
  const cards = dashboard ? [
    [Activity, 'Weighted error rate', rate(dashboard.metrics.errorRate), 'Most errors', dashboard.topErrorService],
    [Clock3, 'Average daily p95', latency(dashboard.metrics.averageDailyP95), 'Slowest service', dashboard.slowestService],
    [DollarSign, 'Net cost', money(dashboard.metrics.netCost), 'Highest spend', dashboard.topCostService],
  ] : []

  return <>
    <header className="topbar"><div><Activity size={22} aria-hidden="true" /> Ops Monitor</div></header>
    <main>
      <div className="heading">
        <h1>Service health</h1>
        {catalog && <p>{catalog.from} to {catalog.to} · {catalog.services.length} service labels</p>}
      </div>
      <section className="panel filters" aria-label="Dashboard filters">
        <label>Service<select name="service" value={filters.service} onChange={change}>
          <option value="">All services</option>
          {catalog?.services.map(service => <option key={service}>{service}</option>)}
        </select></label>
        <label>From<input type="date" name="from" value={filters.from} onChange={change} /></label>
        <label>To<input type="date" name="to" value={filters.to} onChange={change} /></label>
        <label className="search">Search<span><Search size={17} aria-hidden="true" />
          <input type="search" name="search" placeholder="Service or region" value={filters.search} onChange={change} />
        </span></label>
        <button className="reset" onClick={() => { setError(null); setFilters(emptyFilters) }} disabled={!query}>Reset</button>
      </section>
      {invalidRange ? <p className="panel status" role="alert">The start date must be on or before the end date.</p>
        : currentError ? <div className="panel status" role="alert">{currentError.message} <button onClick={() => {
          setError(null)
          setRetry(value => value + 1)
        }}>Retry</button></div>
          : !visible ? <p className="panel status" role="status">Loading service data…</p>
            : !rows.length ? <p className="panel status" role="status">No usage records match these filters.</p>
              : <>
                <section className="cards" aria-label="Key performance indicators">
                  {cards.map(([Icon, title, value, action, service]) => <article className="panel card" key={title}>
                    <div className="card-title"><h2>{title}</h2><Icon size={19} aria-hidden="true" /></div>
                    <strong>{value}</strong>
                    {service && <button className="link" onClick={() => drill(service)}>{action} · {service} <ArrowRight size={15} /></button>}
                  </article>)}
                </section>
                <section className="panel alerts">
                  <h2><AlertTriangle size={19} aria-hidden="true" /> Performance alerts</h2>
                  {dashboard.insights.length ? dashboard.insights.map(({ service, previous, recent, errorRateWorsened, latencyWorsened }) =>
                    <article className="alert" key={service}>
                      <div><strong>{service}</strong><p>{[
                        errorRateWorsened && `Error rate ${rate(previous.errorRate)} → ${rate(recent.errorRate)}`,
                        latencyWorsened && `Average daily p95 ${latency(previous.averageDailyP95)} → ${latency(recent.averageDailyP95)}`,
                      ].filter(Boolean).join(' · ')}</p></div>
                      <button className="link" onClick={() => drill(service)}>Inspect service <ArrowRight size={16} /></button>
                    </article>) : <p>No worsening trend met the thresholds and coverage requirements for this view.</p>}
                  <p className="muted">Final 7 calendar days compared with the prior 7.</p>
                </section>
                <div className="charts">
                  <Trend title="Daily weighted error rate" data={trend} metric="errorRate" format={rate} color="#2360c4" />
                  <Trend title="Average daily p95 latency" data={trend} metric="p95" format={latency} color="#007a77" />
                </div>
                <section className="panel usage">
                  <div className="table-heading"><h2>Usage records</h2><span>{number.format(rows.length)} records</span></div>
                  <div className="table-scroll" tabIndex={0} role="region" aria-label="Usage records table">
                    <table>
                      <thead><tr>{columns.map(([key, label]) => <th key={key} scope="col"
                        aria-sort={sort.key === key ? (sort.ascending ? 'ascending' : 'descending') : undefined}>
                        <button onClick={() => setSort({ key, ascending: sort.key !== key || !sort.ascending })}>{label} <ArrowUpDown size={13} /></button>
                      </th>)}</tr></thead>
                      <tbody>{sorted.map((row, index) => <tr key={index}>
                        <td>{row.date}</td><td>{row.service}</td><td>{row.region}</td>
                        <td>{number.format(row.requests)}</td><td>{number.format(row.errors)}</td>
                        <td>{latency(row.p95_ms)}</td><td className={row.cost_usd < 0 ? 'negative' : undefined}>{money(row.cost_usd)}</td>
                      </tr>)}</tbody>
                    </table>
                  </div>
                </section>
              </>}
      {catalog && <DataQuality quality={catalog.quality} />}
    </main>
  </>
}
