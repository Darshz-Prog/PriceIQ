import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { apiRoutes, normalizeApiError, notifyCartChanged } from "../api/client";
import { useAuth } from "../context/AuthContext";
import {
  Button,
  Empty,
  Field,
  LinkButton,
  Loading,
  Notice,
  PageTitle,
  Status,
  formatDate,
  money,
  titleCase,
} from "../components/UI";

function feedbackFrom(error, action) {
  return { error: normalizeApiError(error, action) };
}

export function CartPage() {
  const { user } = useAuth();
  const [cart, setCart] = useState(null);
  const [loading, setLoading] = useState(true);
  const [feedback, setFeedback] = useState(null);

  async function load(showLoading = false) {
    if (!user) {
      setLoading(false);
      return;
    }
    if (showLoading) setLoading(true);
    try {
      const response = await apiRoutes.cart();
      setCart(response.data);
    } catch (error) {
      setFeedback(feedbackFrom(error, "Loading your cart"));
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    load(true);
  }, [user?.userId]);

  async function run(action, actionName) {
    setFeedback(null);
    try {
      await action();
      notifyCartChanged();
      await load();
    } catch (error) {
      setFeedback(feedbackFrom(error, actionName));
    }
  }

  if (loading) return <Loading label="Loading your cart…" />;
  if (!user) {
    return (
      <Empty
        title="Sign in to open your cart"
        detail="Cart items belong to an account. Sign in, then add products."
        action={<LinkButton to="/login">Sign in</LinkButton>}
      />
    );
  }

  const items = cart?.items || [];
  const itemCount = items.reduce((sum, item) => sum + (item.quantity || 0), 0);

  return (
    <>
      <PageTitle
        title="Cart"
        description={`${itemCount} ${itemCount === 1 ? "item" : "items"} ready to order.`}
        action={
          items.length > 0 ? (
            <Button variant="secondary" onClick={() => run(() => apiRoutes.clearCart(), "Clearing the cart")}>
              Clear cart
            </Button>
          ) : null
        }
      />

      {feedback && (
        <Notice error={feedback.error} success={feedback.success} info={feedback.info} onDismiss={() => setFeedback(null)} />
      )}

      {items.length === 0 ? (
        <Empty
          title="Your cart is empty"
          detail="Add a product from the catalog to start an order."
          action={<LinkButton to="/">Browse catalog</LinkButton>}
        />
      ) : (
        <div className="two-col">
          <div>
            {items.map((item) => (
              <article className="cart-row" key={item.cartItemId}>
                <div className="row-media">
                  {item.productImage ? (
                    <img src={item.productImage} alt={item.productName} />
                  ) : (
                    <span className="fallback">No image</span>
                  )}
                </div>
                <div>
                  <Link className="row-title" to={`/products/${item.productId}`}>
                    {item.productName || `Product #${item.productId}`}
                  </Link>
                  <p className="row-meta">{money(item.priceAtAddition)} each</p>
                  <div className="qty" aria-label={`Quantity for ${item.productName}`}>
                    <button
                      type="button"
                      aria-label="Decrease quantity"
                      disabled={item.quantity <= 1}
                      onClick={() =>
                        run(
                          () => apiRoutes.updateCartQuantity(item.cartItemId, item.quantity - 1),
                          "Updating the quantity",
                        )
                      }
                    >
                      −
                    </button>
                    <span className="num">{item.quantity}</span>
                    <button
                      type="button"
                      aria-label="Increase quantity"
                      onClick={() =>
                        run(
                          () => apiRoutes.updateCartQuantity(item.cartItemId, item.quantity + 1),
                          "Updating the quantity",
                        )
                      }
                    >
                      +
                    </button>
                  </div>
                </div>
                <div className="cart-side">
                  <strong className="num">{money(item.totalPrice)}</strong>
                  <button
                    type="button"
                    className="text-link"
                    onClick={() => run(() => apiRoutes.removeCartItem(item.cartItemId), "Removing this item")}
                  >
                    Remove
                  </button>
                </div>
              </article>
            ))}
          </div>

          <aside className="summary">
            <h2>Order summary</h2>
            <div className="meta-row" style={{ marginTop: 12 }}>
              <span className="muted">Items</span>
              <span className="num">{itemCount}</span>
            </div>
            <div className="meta-row">
              <span className="muted">Subtotal</span>
              <span className="num">{money(cart.totalAmount)}</span>
            </div>
            <div className="summary-total">
              <span>Total</span>
              <span className="num">{money(cart.totalAmount)}</span>
            </div>
            <LinkButton to="/checkout" className="btn-block" >Go to checkout</LinkButton>
            <p className="small muted" style={{ marginTop: 10 }}>
              Shipping and tax are calculated when the order is placed.
            </p>
          </aside>
        </div>
      )}
    </>
  );
}

export function WishlistPage() {
  const { user } = useAuth();
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [feedback, setFeedback] = useState(null);

  async function load(showLoading = false) {
    if (!user) {
      setLoading(false);
      return;
    }
    if (showLoading) setLoading(true);
    try {
      const response = await apiRoutes.wishlist();
      setItems(Array.isArray(response.data) ? response.data : []);
    } catch (error) {
      setFeedback(feedbackFrom(error, "Loading your saved products"));
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    load(true);
  }, [user?.userId]);

  async function remove(productId) {
    setFeedback(null);
    try {
      await apiRoutes.removeWishlist(productId);
      setFeedback({ success: "Product removed from your saved list." });
      await load();
    } catch (error) {
      setFeedback(feedbackFrom(error, "Removing this product"));
    }
  }

  async function moveToCart(productId) {
    setFeedback(null);
    try {
      await apiRoutes.addToCart({ productId, quantity: 1 });
      notifyCartChanged();
      await apiRoutes.removeWishlist(productId);
      setFeedback({ success: "Product moved to your cart." });
      await load();
    } catch (error) {
      setFeedback(feedbackFrom(error, "Moving this product to the cart"));
    }
  }

  if (loading) return <Loading label="Loading saved products…" />;
  if (!user) {
    return (
      <Empty
        title="Sign in to see your saved products"
        detail="Your saved list belongs to an account."
        action={<LinkButton to="/login">Sign in</LinkButton>}
      />
    );
  }

  return (
    <>
      <PageTitle title="Saved" description={`${items.length} ${items.length === 1 ? "product" : "products"} saved for later.`} />
      {feedback && (
        <Notice error={feedback.error} success={feedback.success} info={feedback.info} onDismiss={() => setFeedback(null)} />
      )}

      {items.length === 0 ? (
        <Empty
          title="Nothing saved yet"
          detail="Use Save on a catalog row or the product page to keep an item here."
          action={<LinkButton to="/">Browse catalog</LinkButton>}
        />
      ) : (
        <div className="product-list">
          {items.map((item) => (
            <article className="cart-row" key={item.wishlistId || item.productId}>
              <div className="row-media">
                {item.productImage ? (
                  <img src={item.productImage} alt={item.productName} />
                ) : (
                  <span className="fallback">No image</span>
                )}
              </div>
              <div>
                <Link className="row-title" to={`/products/${item.productId}`}>
                  {item.productName || `Product #${item.productId}`}
                </Link>
                <p className="row-meta">{[item.brand, item.category].filter(Boolean).join(" · ") || "Saved product"}</p>
                <p className="small muted" style={{ marginTop: 4 }}>
                  The saved-products response does not include a price. Open the product for the current price.
                </p>
              </div>
              <div className="cart-side">
                <Button size="sm" onClick={() => moveToCart(item.productId)}>Move to cart</Button>
                <button type="button" className="text-link" onClick={() => remove(item.productId)}>
                  Remove
                </button>
              </div>
            </article>
          ))}
        </div>
      )}
    </>
  );
}

export function AccountPage() {
  const { user, signOut } = useAuth();
  const navigate = useNavigate();
  const [orders, setOrders] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!user) {
      setLoading(false);
      return;
    }
    apiRoutes
      .orderHistory()
      .then((response) => setOrders(Array.isArray(response.data) ? response.data : []))
      .catch((requestError) => setError(normalizeApiError(requestError, "Loading your orders")))
      .finally(() => setLoading(false));
  }, [user?.userId]);

  if (!user) {
    return (
      <Empty
        title="Sign in to view your account"
        detail="Orders and account details require a session."
        action={<LinkButton to="/login">Sign in</LinkButton>}
      />
    );
  }

  return (
    <>
      <PageTitle
        title={`Hello, ${user.firstName || "there"}`}
        description="Your account details and order history."
        action={
          <Button
            variant="secondary"
            onClick={() => {
              signOut();
              navigate("/login");
            }}
          >
            Sign out
          </Button>
        }
      />

      <div className="profile-grid">
        <section className="panel profile">
          <div className="avatar" aria-hidden="true">
            {(user.firstName || "?")[0]}
            {(user.lastName || "")[0]}
          </div>
          <h2>{[user.firstName, user.lastName].filter(Boolean).join(" ") || "Account"}</h2>
          <p className="small muted" style={{ marginTop: 4 }}>{user.email}</p>
          <div className="meta-list">
            <div className="meta-row">
              <dt>Account id</dt>
              <dd className="num">#{user.userId}</dd>
            </div>
            <div className="meta-row">
              <dt>Role</dt>
              <dd>{titleCase(user.role) || "User"}</dd>
            </div>
          </div>
          <p className="small muted" style={{ marginTop: 12 }}>
            Profile editing is not available. The backend has no profile update or password-change endpoint.
          </p>
          <div className="buy-actions">
            <LinkButton to="/wishlist" variant="secondary">Saved products</LinkButton>
            <LinkButton to="/cart" variant="secondary">Cart</LinkButton>
          </div>
        </section>

        <section>
          <div className="section-head">
            <h2>Orders</h2>
            <span className="small muted">{orders.length} {orders.length === 1 ? "order" : "orders"}</span>
          </div>
          {error && <Notice error={error} />}
          {loading ? (
            <Loading label="Loading orders…" />
          ) : orders.length === 0 ? (
            <Empty
              title="No orders yet"
              detail="Orders appear here after you complete checkout."
              action={<LinkButton to="/">Browse catalog</LinkButton>}
            />
          ) : (
            <div>
              {orders.map((order) => (
                <Link className="order-row" key={order.orderId} to={`/orders/${order.orderId}`}>
                  <span>
                    <strong>{order.orderNumber || `Order #${order.orderId}`}</strong>
                    <span className="small muted" style={{ display: "block", marginTop: 3 }}>
                      {formatDate(order.createdAt)} · {order.items?.length || 0} line items
                    </span>
                  </span>
                  <span style={{ display: "flex", alignItems: "center", gap: 12 }}>
                    <Status value={order.orderStatus} />
                    <strong className="num">{money(order.totalAmount)}</strong>
                  </span>
                </Link>
              ))}
            </div>
          )}
        </section>
      </div>
    </>
  );
}

export function CheckoutPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [cart, setCart] = useState(null);
  const [form, setForm] = useState({
    shippingAddress: "",
    city: "",
    state: "",
    country: "India",
    postalCode: "",
    couponCode: "",
  });
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [order, setOrder] = useState(null);

  useEffect(() => {
    if (!user) {
      setLoading(false);
      return;
    }
    apiRoutes
      .cart()
      .then((response) => setCart(response.data))
      .catch((requestError) => setError(normalizeApiError(requestError, "Loading your cart")))
      .finally(() => setLoading(false));
  }, [user?.userId]);

  function change(event) {
    setForm({ ...form, [event.target.name]: event.target.value });
  }

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const response = await apiRoutes.createOrder({
        items: (cart?.items || []).map((item) => ({
          productId: item.productId,
          quantity: item.quantity,
        })),
        ...form,
      });
      setOrder(response.data);
      await apiRoutes.clearCart().catch(() => {});
      notifyCartChanged();
    } catch (requestError) {
      setError(normalizeApiError(requestError, "Placing your order"));
    } finally {
      setBusy(false);
    }
  }

  if (loading) return <Loading label="Loading checkout…" />;
  if (!user) {
    return (
      <Empty
        title="Sign in before checkout"
        detail="Orders can only be placed by a signed-in account."
        action={<LinkButton to="/login">Sign in</LinkButton>}
      />
    );
  }

  if (order) {
    return (
      <div className="auth-wrap">
        <div className="auth-card">
          <h1>Order placed</h1>
          <p className="lede">
            Order {order.orderNumber || `#${order.orderId}`} was created for {money(order.totalAmount)}.
          </p>
          <p className="small muted" style={{ marginTop: 10 }}>
            Keep the order number. Payment is a separate step and the backend payment service is marked unfinished.
          </p>
          <div className="buy-actions">
            <Button onClick={() => navigate(`/orders/${order.orderId}`)}>View order</Button>
            <Button variant="secondary" onClick={() => navigate("/")}>Continue shopping</Button>
          </div>
        </div>
      </div>
    );
  }

  const items = cart?.items || [];

  return (
    <>
      <PageTitle title="Checkout" description="Confirm the delivery address, then place the order." />
      {error && <Notice error={error} />}

      {items.length === 0 ? (
        <Empty
          title="Your cart is empty"
          detail="Add products before starting checkout."
          action={<LinkButton to="/">Browse catalog</LinkButton>}
        />
      ) : (
        <div className="two-col">
          <form className="panel" onSubmit={submit}>
            <h2 style={{ fontSize: "1.15rem", fontWeight: 600 }}>Delivery address</h2>
            <div style={{ display: "grid", gap: 12, marginTop: 14 }}>
              <Field label="Street address" name="shippingAddress" required value={form.shippingAddress} onChange={change} placeholder="House number, street, area" />
              <div className="field-row">
                <Field label="City" name="city" required value={form.city} onChange={change} />
                <Field label="State" name="state" required value={form.state} onChange={change} />
              </div>
              <div className="field-row">
                <Field label="Postal code" name="postalCode" required value={form.postalCode} onChange={change} />
                <Field label="Country" name="country" required value={form.country} onChange={change} />
              </div>
              <Field label="Coupon code (optional)" name="couponCode" value={form.couponCode} onChange={change} placeholder="If you have one" />
            </div>
            <Button type="submit" className="btn-block" style={{ marginTop: 16 }} disabled={busy}>
              {busy ? "Placing order…" : `Place order for ${money(cart.totalAmount)}`}
            </Button>
          </form>

          <aside className="summary">
            <h2>Items in this order</h2>
            {items.map((item) => (
              <div className="meta-row" key={item.cartItemId} style={{ marginTop: 10 }}>
                <span>
                  {item.productName}
                  <span className="small muted" style={{ display: "block", marginTop: 2 }}>
                    Quantity {item.quantity}
                  </span>
                </span>
                <span className="num">{money(item.totalPrice)}</span>
              </div>
            ))}
            <div className="summary-total">
              <span>Total</span>
              <span className="num">{money(cart.totalAmount)}</span>
            </div>
          </aside>
        </div>
      )}
    </>
  );
}

export function OrderDetailPage() {
  const { id } = useParams();
  const [order, setOrder] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!id) return;
    apiRoutes
      .order(id)
      .then((response) => setOrder(response.data))
      .catch((requestError) => setError(normalizeApiError(requestError, "Loading this order")))
      .finally(() => setLoading(false));
  }, [id]);

  if (loading) return <Loading label="Loading order…" />;
  if (error) return <Notice error={error} />;
  if (!order) return <Empty title="Order not found" detail="Check the order number and try again." />;

  const items = order.items || [];

  return (
    <>
      <PageTitle
        title={order.orderNumber || `Order #${order.orderId}`}
        description={`Placed ${formatDate(order.createdAt)}.`}
        action={<Status value={order.orderStatus} />}
      />

      <div className="two-col">
        <div>
          <section className="panel">
            <h2 style={{ fontSize: "1.1rem", fontWeight: 600 }}>Items</h2>
            {items.map((item) => (
              <div className="meta-row" key={item.orderItemId} style={{ marginTop: 12 }}>
                <span>
                  <Link to={`/products/${item.productId}`}>{item.productName}</Link>
                  <span className="small muted" style={{ display: "block", marginTop: 2 }}>
                    {money(item.pricePerUnit)} × {item.quantity}
                  </span>
                </span>
                <span className="num">{money(item.totalPrice)}</span>
              </div>
            ))}
            <div className="summary-total">
              <span>Order total</span>
              <span className="num">{money(order.totalAmount)}</span>
            </div>
          </section>

          <section className="panel" style={{ marginTop: 16 }}>
            <h2 style={{ fontSize: "1.1rem", fontWeight: 600 }}>Delivery</h2>
            <p style={{ marginTop: 10 }}>{order.shippingAddress}</p>
            <p className="small muted" style={{ marginTop: 3 }}>
              {[order.city, order.state, order.postalCode, order.country].filter(Boolean).join(", ")}
            </p>
            {order.trackingNumber && (
              <p className="small" style={{ marginTop: 8 }}>Tracking number: {order.trackingNumber}</p>
            )}
          </section>
        </div>

        <PaymentForm order={order} />
      </div>
    </>
  );
}

function PaymentForm({ order }) {
  const navigate = useNavigate();
  const [method, setMethod] = useState("UPI");
  const [transactionId, setTransactionId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const response = await apiRoutes.processPayment({
        orderId: order.orderId,
        paymentMethod: method,
        transactionId,
      });
      if (response.data?.paymentId) navigate(`/payments/${response.data.paymentId}`);
      else setError({ title: "Payment returned no id", message: "The backend accepted the request but returned no payment id. Check the order before retrying." });
    } catch (requestError) {
      setError(normalizeApiError(requestError, "Processing the payment"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <aside className="summary">
      <h2>Payment</h2>
      <p className="small muted" style={{ marginTop: 6 }}>
        The backend payment service is marked unfinished. This form calls the live endpoint, but treat the result as a test.
      </p>
      {error && <Notice error={error} />}
      <form onSubmit={submit} style={{ marginTop: 12, display: "grid", gap: 12 }}>
        <label className="field">
          <span>Payment method</span>
          <select value={method} onChange={(event) => setMethod(event.target.value)}>
            {["CARD", "UPI", "NET_BANKING", "WALLET", "CASH_ON_DELIVERY"].map((value) => (
              <option key={value} value={value}>{titleCase(value)}</option>
            ))}
          </select>
        </label>
        <Field
          label="Transaction reference"
          required
          value={transactionId}
          onChange={(event) => setTransactionId(event.target.value)}
          placeholder="Reference from your payment app"
        />
        <Button type="submit" className="btn-block" disabled={busy}>
          {busy ? "Processing…" : `Pay ${money(order.totalAmount)}`}
        </Button>
      </form>
    </aside>
  );
}

export function PaymentDetailPage() {
  const { id } = useParams();
  const [payment, setPayment] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!id) return;
    apiRoutes
      .payment(id)
      .then((response) => setPayment(response.data))
      .catch((requestError) => setError(normalizeApiError(requestError, "Loading this payment")))
      .finally(() => setLoading(false));
  }, [id]);

  if (loading) return <Loading label="Loading payment…" />;
  if (error) return <Notice error={error} />;
  if (!payment) return <Empty title="Payment not found" detail="Check the payment id and try again." />;

  return (
    <>
      <PageTitle
        title={`Payment #${payment.paymentId}`}
        description="Receipt returned by the payment endpoint."
        action={<Status value={payment.paymentStatus} />}
      />
      <div className="auth-wrap" style={{ marginLeft: 0 }}>
        <div className="auth-card">
          <div className="summary-total" style={{ marginTop: 0, borderTop: 0, paddingTop: 0 }}>
            <span>Amount</span>
            <span className="num">{money(payment.amount)}</span>
          </div>
          <dl className="meta-list">
            {[
              ["Order", `#${payment.orderId}`],
              ["Transaction", payment.transactionId],
              ["Method", titleCase(payment.paymentMethod)],
              ["Gateway", payment.paymentGateway || "Internal"],
              ["Created", formatDate(payment.createdAt, true)],
            ].map(([label, value]) => (
              <div className="meta-row" key={label}>
                <dt>{label}</dt>
                <dd>{value ?? "—"}</dd>
              </div>
            ))}
          </dl>
          <p className="small muted" style={{ marginTop: 12 }}>
            Payment handling is marked unfinished in the backend. Do not treat this receipt as proof of a real charge.
          </p>
          <div className="buy-actions">
            <LinkButton to={`/orders/${payment.orderId}`} variant="secondary">View order</LinkButton>
            <LinkButton to="/">Back to catalog</LinkButton>
          </div>
        </div>
      </div>
    </>
  );
}
