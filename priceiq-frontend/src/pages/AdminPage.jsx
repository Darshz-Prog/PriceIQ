import { useEffect, useState } from "react";
import { apiRoutes, normalizeApiError } from "../api/client";
import { useAuth } from "../context/AuthContext";
import {
  Button,
  Empty,
  Field,
  Loading,
  Notice,
  PageTitle,
  money,
  number,
} from "../components/UI";

const emptyProduct = {
  name: "",
  description: "",
  sku: "",
  brand: "",
  category: "",
  basePrice: "",
  currentPrice: "",
  stockQuantity: "10",
  active: true,
};

export function AdminPage() {
  const { user } = useAuth();
  const [analytics, setAnalytics] = useState(null);
  const [trending, setTrending] = useState([]);
  const [conversion, setConversion] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [feedback, setFeedback] = useState(null);
  const [form, setForm] = useState(emptyProduct);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (user?.role !== "ADMIN") {
      setLoading(false);
      return;
    }
    Promise.all([apiRoutes.analytics(), apiRoutes.trending(), apiRoutes.conversionRate()])
      .then(([analyticsResponse, trendingResponse, conversionResponse]) => {
        setAnalytics(analyticsResponse.data);
        setTrending(Array.isArray(trendingResponse.data) ? trendingResponse.data : []);
        setConversion(conversionResponse.data);
      })
      .catch((requestError) => setError(normalizeApiError(requestError, "Loading analytics")))
      .finally(() => setLoading(false));
  }, [user?.role]);

  async function createProduct(event) {
    event.preventDefault();
    setBusy(true);
    setFeedback(null);
    try {
      const response = await apiRoutes.createProduct({
        ...form,
        basePrice: Number(form.basePrice),
        currentPrice: Number(form.currentPrice),
        stockQuantity: Number(form.stockQuantity),
      });
      setFeedback({ success: `${response.data.name} was created with id #${response.data.id}.` });
      setForm(emptyProduct);
    } catch (requestError) {
      setFeedback({ error: normalizeApiError(requestError, "Creating the product") });
    } finally {
      setBusy(false);
    }
  }

  if (user?.role !== "ADMIN") {
    return (
      <Empty
        title="Admin access required"
        detail="Sign in with an ADMIN account to view store analytics and create products."
      />
    );
  }

  const kpis = [
    ["Revenue", money(analytics?.totalRevenue)],
    ["Orders", number(analytics?.totalOrders)],
    ["Accounts", number(analytics?.totalUsers)],
    ["Products", number(analytics?.totalProducts)],
    ["Events", number(analytics?.totalEvents)],
    ["Reviews", number(analytics?.totalReviews)],
  ];

  return (
    <>
      <PageTitle
        title="Admin"
        description="Store totals, order status, trending products, and product creation."
      />

      {feedback && (
        <Notice
          error={feedback.error}
          success={feedback.success}
          info={feedback.info}
          onDismiss={() => setFeedback(null)}
        />
      )}
      {error && <Notice error={error} />}

      {loading ? (
        <Loading label="Loading analytics…" />
      ) : (
        <>
          <div className="kpi-grid">
            {kpis.map(([label, value]) => (
              <div className="kpi" key={label}>
                <span>{label}</span>
                <strong>{value}</strong>
              </div>
            ))}
          </div>

          <div className="two-col section">
            <section className="panel">
              <h2 style={{ fontSize: "1.1rem", fontWeight: 600 }}>Orders by status</h2>
              {analytics?.ordersByStatus && Object.keys(analytics.ordersByStatus).length ? (
                <div className="bar-list">
                  {Object.entries(analytics.ordersByStatus).map(([status, count]) => {
                    const max = Math.max(1, ...Object.values(analytics.ordersByStatus).map(Number));
                    return (
                      <div className="bar-row" key={status}>
                        <span>{status.toLowerCase().replace(/_/g, " ")}</span>
                        <div className="bar-track">
                          <div className="bar-fill" style={{ width: `${(Number(count) / max) * 100}%` }} />
                        </div>
                        <strong>{count}</strong>
                      </div>
                    );
                  })}
                </div>
              ) : (
                <p className="small muted" style={{ marginTop: 10 }}>No orders yet.</p>
              )}

              <h2 style={{ fontSize: "1.1rem", fontWeight: 600, marginTop: 22 }}>Events by type</h2>
              <div className="bar-list">
                {Object.entries(analytics?.eventsByType || {}).map(([type, count]) => (
                  <div className="meta-row" key={type}>
                    <dt>{type.toLowerCase().replace(/_/g, " ")}</dt>
                    <dd className="num">{count}</dd>
                  </div>
                ))}
              </div>
            </section>

            <section className="panel">
              <h2 style={{ fontSize: "1.1rem", fontWeight: 600 }}>Conversion</h2>
              <p className="lede" style={{ fontSize: "1.6rem", marginTop: 8 }}>
                {conversion != null ? `${Number(conversion).toFixed(2)}%` : "—"}
              </p>
              <p className="small muted">Orders divided by tracked events, from the conversion-rate endpoint.</p>
              <div className="bar-list" style={{ marginTop: 16 }}>
                {Object.entries(analytics?.conversionRates || {}).map(([label, value]) => (
                  <div className="meta-row" key={label}>
                    <dt>{label}</dt>
                    <dd className="num">{String(value)}</dd>
                  </div>
                ))}
              </div>
              <p className="small" style={{ marginTop: 16 }}>
                These endpoints are authenticated but not role-gated by the backend. This page gates them in the UI.
              </p>
            </section>
          </div>

          <section className="section">
            <div className="section-head">
              <h2>Trending products</h2>
              <span className="small muted">View-count ranking</span>
            </div>
            {trending.length === 0 ? (
              <Empty title="No trending products" detail="The analytics endpoint returned an empty list." />
            ) : (
              <div className="product-list">
                {trending.map((product) => (
                  <div className="meta-row" key={product.id || product.productId || product.name} style={{ padding: "12px 0" }}>
                    <dt>{product.name || product.productName || `Product #${product.id || product.productId}`}</dt>
                    <dd>{product.category || "—"}</dd>
                  </div>
                ))}
              </div>
            )}
          </section>

          <section className="section">
            <div className="section-head">
              <h2>Create a product</h2>
              <span className="small muted">POST /api/v1/products</span>
            </div>
            <form className="panel" onSubmit={createProduct}>
              <div className="field-row">
                <Field label="Name" required value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} />
                <Field label="SKU" required value={form.sku} onChange={(event) => setForm({ ...form, sku: event.target.value })} />
              </div>
              <div style={{ marginTop: 12 }}>
                <Field label="Description" value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} />
              </div>
              <div className="field-row" style={{ marginTop: 12 }}>
                <Field label="Brand" required value={form.brand} onChange={(event) => setForm({ ...form, brand: event.target.value })} />
                <Field label="Category" required value={form.category} onChange={(event) => setForm({ ...form, category: event.target.value })} />
              </div>
              <div className="field-row" style={{ marginTop: 12 }}>
                <Field label="Base price (₹)" type="number" min="0.01" step="0.01" required value={form.basePrice} onChange={(event) => setForm({ ...form, basePrice: event.target.value })} />
                <Field label="Current price (₹)" type="number" min="0.01" step="0.01" required value={form.currentPrice} onChange={(event) => setForm({ ...form, currentPrice: event.target.value })} />
              </div>
              <div className="field-row" style={{ marginTop: 12 }}>
                <Field label="Stock quantity" type="number" min="0" required value={form.stockQuantity} onChange={(event) => setForm({ ...form, stockQuantity: event.target.value })} />
                <label className="field" style={{ alignSelf: "end" }}>
                  <span>Status</span>
                  <span style={{ display: "flex", gap: 8, alignItems: "center", padding: "9px 0" }}>
                    <input
                      type="checkbox"
                      checked={form.active}
                      onChange={(event) => setForm({ ...form, active: event.target.checked })}
                      style={{ width: "auto" }}
                    />
                    Active and available
                  </span>
                </label>
              </div>
              <Button type="submit" style={{ marginTop: 16 }} disabled={busy}>
                {busy ? "Creating…" : "Create product"}
              </Button>
            </form>
          </section>

          <section className="section">
            <div className="section-head">
              <h2>Not available</h2>
              <span className="small muted">No live endpoint</span>
            </div>
            <div className="panel">
              <p>
                Pricing weight updates, the ML model reload, admin metrics, and create-admin are not available.
                The backend <code>AdminController</code> is fully commented out.
              </p>
              <p className="small muted" style={{ marginTop: 8 }}>
                Product update and delete endpoints exist under <code>/api/v1/products/{"{id}"}</code>, but this page
                does not offer them yet.
              </p>
            </div>
          </section>
        </>
      )}
    </>
  );
}
