// Deterministic demo trend for catalog rows.
// The backend has no 30-day daily price series and no batch history endpoint.
// Everything returned here is mock data and is labelled in the UI.
export const MOCK = true;

function hash(id) {
  const n = Number(id) || 1;
  return (n * 2654435761) % 2147483647;
}

function seeded(seed) {
  let value = seed % 2147483647;
  if (value <= 0) value += 2147483646;
  return () => {
    value = (value * 16807) % 2147483647;
    return (value - 1) / 2147483646;
  };
}

export function getCatalogTrend(product) {
  const id = Number(product?.id) || 1;
  const current = Number(product?.currentPrice ?? product?.basePrice) || 0;
  const rand = seeded(hash(id));
  const direction = id % 3 === 0 ? 1 : -1;
  const start = current * (1 - direction * (0.03 + rand() * 0.08));
  const points = [];
  for (let i = 0; i < 30; i += 1) {
    const progress = i / 29;
    const drift = start + (current - start) * progress;
    const noise = direction * current * 0.012 * Math.sin(i * 1.7 + id) * (0.4 + rand());
    points.push(Math.max(1, Math.round(drift + noise)));
  }
  points[29] = current;
  const first = points[0];
  const delta = current - first;

  return {
    points,
    delta,
    deltaPct: first ? (delta / first) * 100 : 0,
    mock: MOCK,
    label: "Sample trend",
  };
}
