import { formatDate, money } from "./UI";

function scalePoints(values, width, height) {
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  return values.map((value, index) => ({
    x: values.length === 1 ? width : (index / (values.length - 1)) * width,
    y: height - ((value - min) / span) * height,
  }));
}

export function Sparkline({
  points = [],
  width = 120,
  height = 32,
  animate = false,
  label = "Price trend",
}) {
  if (!Array.isArray(points) || points.length < 2) return null;
  const scaled = scalePoints(points, width, height);
  const line = scaled
    .map((point, index) => `${index === 0 ? "M" : "L"}${point.x.toFixed(2)},${point.y.toFixed(2)}`)
    .join(" ");
  const area = `${line} L${width},${height} L0,${height} Z`;
  const last = scaled[scaled.length - 1];

  return (
    <svg
      className="sparkline"
      viewBox={`0 0 ${width} ${height}`}
      width={width}
      height={height}
      role="img"
      aria-label={label}
      preserveAspectRatio="none"
    >
      <path className="area" d={area} />
      <path
        className={`line ${animate ? "sparkline-draw" : ""}`}
        d={line}
        pathLength="1"
      />
      <circle cx={last.x} cy={last.y} r="2.4" />
    </svg>
  );
}

export function PriceHistoryChart({ history = [], currentPrice, animate = false }) {
  if (!Array.isArray(history) || history.length === 0) return null;

  const events = history
    .filter((event) => event?.createdAt && Number.isFinite(Number(event.newPrice)))
    .map((event) => ({
      ...event,
      time: new Date(event.createdAt).getTime(),
      oldPrice: Number(event.oldPrice),
      newPrice: Number(event.newPrice),
    }))
    .filter((event) => Number.isFinite(event.time))
    .sort((a, b) => a.time - b.time);

  if (events.length === 0) return null;

  const width = 720;
  const height = 220;
  const pad = { top: 14, right: 14, bottom: 28, left: 54 };
  const plotW = width - pad.left - pad.right;
  const plotH = height - pad.top - pad.bottom;

  const firstTime = events[0].time;
  const lastTime = Math.max(Date.now(), events[events.length - 1].time);
  const timeSpan = lastTime - firstTime || 1;

  const values = [events[0].oldPrice, ...events.map((event) => event.newPrice), Number(currentPrice)]
    .filter((value) => Number.isFinite(value));
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;

  const x = (time) => pad.left + ((time - firstTime) / timeSpan) * plotW;
  const y = (value) => pad.top + plotH - ((value - min) / span) * plotH;

  let step = `M${x(events[0].time).toFixed(2)},${y(events[0].oldPrice).toFixed(2)}`;
  let previous = events[0].oldPrice;
  events.forEach((event) => {
    const eventX = x(event.time).toFixed(2);
    step += ` L${eventX},${y(previous).toFixed(2)} L${eventX},${y(event.newPrice).toFixed(2)}`;
    previous = event.newPrice;
  });
  step += ` L${x(lastTime).toFixed(2)},${y(previous).toFixed(2)}`;
  const area = `${step} L${x(lastTime).toFixed(2)},${(pad.top + plotH).toFixed(2)} L${x(firstTime).toFixed(2)},${(pad.top + plotH).toFixed(2)} Z`;

  return (
    <div className="chart-wrap">
      <svg
        className="chart-svg"
        viewBox={`0 0 ${width} ${height}`}
        role="img"
        aria-label={`Price history from ${formatDate(events[0].createdAt)} to today. Lowest ${money(min)}, highest ${money(max)}.`}
      >
        {[0, 0.5, 1].map((fraction) => {
          const lineY = pad.top + plotH * fraction;
          return (
            <line
              key={fraction}
              className="chart-grid"
              x1={pad.left}
              x2={width - pad.right}
              y1={lineY}
              y2={lineY}
            />
          );
        })}
        <path className="chart-area" d={area} />
        <path className={`chart-line ${animate ? "sparkline-draw" : ""}`} d={step} pathLength="1" />
        <text className="chart-axis-label" x={4} y={pad.top + 4}>
          {money(max)}
        </text>
        <text className="chart-axis-label" x={4} y={pad.top + plotH}>
          {money(min)}
        </text>
        <text className="chart-axis-label" x={pad.left} y={height - 8}>
          {formatDate(events[0].createdAt)}
        </text>
        <text className="chart-axis-label" x={width - pad.right} y={height - 8} textAnchor="end">
          Today
        </text>
      </svg>
      <div className="chart-meta">
        <span>{events.length} recorded price {events.length === 1 ? "change" : "changes"}</span>
        <span>From recorded price changes</span>
      </div>
    </div>
  );
}
