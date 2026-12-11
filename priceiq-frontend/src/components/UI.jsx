import { Link } from "react-router-dom";

export function money(value) {
  const n = Number(value);
  return Number.isFinite(n)
    ? new Intl.NumberFormat("en-IN", {
        style: "currency",
        currency: "INR",
        maximumFractionDigits: 0,
      }).format(n)
    : "—";
}

export function number(value) {
  const n = Number(value);
  return Number.isFinite(n)
    ? new Intl.NumberFormat("en-IN").format(n)
    : "—";
}

export function titleCase(value) {
  const text = String(value || "").toLowerCase().replace(/_/g, " ").trim();
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : "";
}

export function formatDate(value, withTime = false) {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleDateString("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
    ...(withTime ? { hour: "numeric", minute: "2-digit" } : {}),
  });
}

export function Button({
  children,
  variant = "primary",
  size = "md",
  className = "",
  loading = false,
  ...props
}) {
  const variants = {
    primary: "btn btn-primary",
    secondary: "btn",
    quiet: "btn btn-quiet",
  };
  return (
    <button
      className={`${variants[variant] || variants.primary} ${size === "sm" ? "btn-sm" : ""} ${className}`}
      aria-busy={loading || undefined}
      {...props}
    >
      {loading ? "Working…" : children}
    </button>
  );
}

export function LinkButton({ to, children, variant = "primary", className = "" }) {
  return (
    <Link
      to={to}
      className={`btn ${variant === "primary" ? "btn-primary" : ""} ${className}`}
    >
      {children}
    </Link>
  );
}

export function Field({ label, helper, className = "", ...props }) {
  return (
    <label className={`field ${className}`}>
      {label && <span>{label}</span>}
      {props.rows ? <textarea {...props} /> : <input {...props} />}
      {helper && <span className="field-help">{helper}</span>}
    </label>
  );
}

export function Notice({ error, success, info, children, action, onDismiss }) {
  let body = children;
  let title = null;

  if (typeof error === "string") {
    title = "Something failed";
    body = error;
  } else if (error) {
    title = error.title;
    body = error.message;
  } else if (success) {
    title = "Done";
    body = success;
  } else if (info) {
    title = "Note";
    body = info;
  }

  return (
    <div className={`notice ${!error && !success ? "notice-info" : ""}`} role={error ? "alert" : "status"}>
      {title && <strong>{title}</strong>}
      <div>{body}</div>
      {action}
      {onDismiss && (
        <button type="button" className="text-link" onClick={onDismiss} style={{ marginTop: 8 }}>
          Dismiss
        </button>
      )}
    </div>
  );
}

export function Empty({ title, detail, action }) {
  return (
    <div className="empty">
      <svg
        className="empty-doodle"
        viewBox="0 0 64 64"
        role="img"
        aria-hidden="true"
        focusable="false"
      >
        <path
          d="M18 8h20l12 12v28a4 4 0 0 1-4 4H18a4 4 0 0 1-4-4V12a4 4 0 0 1 4-4Z"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinejoin="round"
        />
        <circle cx="27" cy="20" r="3" fill="currentColor" />
        <path
          d="M24 44l7-7 5 5 9-12"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.4"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
      <h2>{title}</h2>
      {detail && <p>{detail}</p>}
      {action}
    </div>
  );
}

export function Loading({ label = "Loading…" }) {
  return (
    <div className="loading" role="status">
      <span className="loading-dots" aria-hidden="true">
        <i />
        <i />
        <i />
      </span>
      <p>{label}</p>
    </div>
  );
}

export function PageTitle({ title, description, action }) {
  return (
    <div className="page-head">
      <div>
        <h1>{title}</h1>
        {description && <p className="lede">{description}</p>}
      </div>
      {action}
    </div>
  );
}

export function SectionHead({ title, aside, id }) {
  return (
    <div className="section-head">
      <h2 id={id}>{title}</h2>
      {aside}
    </div>
  );
}

export function PriceTag({ value, large = false }) {
  return <span className={`price-tag ${large ? "large" : ""}`}>{money(value)}</span>;
}

export function Delta({ value, pct, period = "30 days", showPct = true }) {
  const n = Number(value);
  if (!Number.isFinite(n) || n === 0) {
    return (
      <span className="delta delta-flat">
        {period ? `No change in ${period}` : "No price change recorded"}
      </span>
    );
  }
  const down = n < 0;
  const suffix = period ? ` in ${period}` : " since the last change";
  return (
    <span className={`delta ${down ? "delta-down" : "delta-up"}`}>
      {down ? "Dropped" : "Rose"} {money(Math.abs(n))}
      {showPct && Number.isFinite(Number(pct))
        ? ` (${Math.abs(Number(pct)).toFixed(1)}%)`
        : ""}
      {suffix}
    </span>
  );
}

export function RatingStars({ rating = 0, totalReviews, size = "0.9rem" }) {
  const rounded = Math.round(Number(rating) || 0);
  return (
    <span className="stars" style={{ fontSize: size }} aria-label={`${Number(rating || 0).toFixed(1)} out of 5`}>
      {[1, 2, 3, 4, 5].map((star) => (
        <span key={star} className={star <= rounded ? "star-on" : "star-off"} aria-hidden="true">
          ★
        </span>
      ))}
      {totalReviews != null && (
        <span className="muted small" style={{ marginLeft: 4 }}>
          ({totalReviews})
        </span>
      )}
    </span>
  );
}

export function Status({ value }) {
  return <span className="status">{titleCase(value) || "Unknown"}</span>;
}

