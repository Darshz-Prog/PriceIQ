import { Link } from "react-router-dom";
import { Heart } from "lucide-react";
import { getCatalogTrend } from "../api/mock";
import { Sparkline } from "./Sparkline";
import { Delta, PriceTag, money } from "./UI";
import {
  categoryTint,
  imageAlt,
  initials,
  isSoldOut,
  plateNumber,
  primaryImage,
} from "../lib/products";

function ProductMedia({ product, className }) {
  const image = primaryImage(product);
  const tint = categoryTint(product.category);
  return (
    <div className={`${className} ${tint} ${image ? "" : "is-plate"}`}>
      {image ? (
        <img src={image} alt={imageAlt(product, image)} loading="lazy" />
      ) : (
        <>
          <span className="plate-no" aria-hidden="true">{plateNumber(product.id)}</span>
          <span className="media-initials" aria-hidden="true">
            {initials(product.name)}
          </span>
          <span className="plate-label" aria-hidden="true">
            {product.category || "Product"}
          </span>
        </>
      )}
    </div>
  );
}

function CardActions({ product, onAdd, onSave, busy, added, saved }) {
  const soldOut = isSoldOut(product);
  return (
    <div className="card-actions">
      <button
        type="button"
        className="btn btn-primary btn-sm"
        onClick={() => onAdd?.(product)}
        disabled={soldOut || busy}
        aria-busy={busy || undefined}
      >
        {soldOut ? "Out of stock" : added ? "Added to cart" : "Add to cart"}
      </button>
      {onSave && (
        <button
          type="button"
          className={`icon-btn ${saved ? "is-saved" : ""}`}
          onClick={() => onSave(product)}
          aria-pressed={saved}
          aria-label={saved ? `Saved ${product.name}` : `Save ${product.name}`}
        >
          <Heart size={16} aria-hidden="true" fill={saved ? "currentColor" : "none"} />
          <span>{saved ? "Saved" : "Save"}</span>
        </button>
      )}
    </div>
  );
}

export function ProductCard({ product, onAdd, onSave, busy, added, saved }) {
  if (!product) return null;
  const trend = getCatalogTrend(product);
  const discounted = Number(product.basePrice) > Number(product.currentPrice);

  return (
    <article className="product-card">
      <Link
        className="card-overlay"
        to={`/products/${product.id}`}
        aria-label={`View ${product.name}`}
      />
      <ProductMedia product={product} className="card-media" />
      <div className="card-body">
        <h2 className="card-name">{product.name}</h2>
        <p className="card-brand">
          {[product.brand, product.category].filter(Boolean).join(" · ") || "Uncategorised"}
        </p>
        <div className="card-price">
          <PriceTag value={product.currentPrice} />
          {discounted && <span className="price-old">{money(product.basePrice)}</span>}
        </div>
        <p className="card-delta">
          <Delta value={trend.delta} pct={trend.deltaPct} showPct={false} />
        </p>
        <div className="card-trend">
          <Sparkline
            points={trend.points}
            width={104}
            height={26}
            label={`Sample 30-day price trend for ${product.name}`}
          />
          <span className="small muted">30-day trend</span>
        </div>
        <CardActions
          product={product}
          onAdd={onAdd}
          onSave={onSave}
          busy={busy}
          added={added}
          saved={saved}
        />
      </div>
    </article>
  );
}

export function ProductListRow({ product, onAdd, onSave, busy, added, saved }) {
  if (!product) return null;
  const trend = getCatalogTrend(product);
  const discounted = Number(product.basePrice) > Number(product.currentPrice);

  return (
    <article className="list-row">
      <Link
        className="list-row-overlay"
        to={`/products/${product.id}`}
        aria-label={`View ${product.name}`}
      />
      <ProductMedia product={product} className="list-media" />
      <div className="list-main">
        <h2 className="card-name">{product.name}</h2>
        <p className="card-brand">
          {[product.brand, product.category].filter(Boolean).join(" · ") || "Uncategorised"}
        </p>
        <p className="card-delta">
          <Delta value={trend.delta} pct={trend.deltaPct} showPct={false} />
        </p>
      </div>
      <div className="list-price">
        <PriceTag value={product.currentPrice} />
        {discounted && <span className="price-old">{money(product.basePrice)}</span>}
      </div>
      <div className="list-trend">
        <Sparkline
          points={trend.points}
          width={112}
          height={28}
          label={`Sample 30-day price trend for ${product.name}`}
        />
      </div>
      <CardActions
        product={product}
        onAdd={onAdd}
        onSave={onSave}
        busy={busy}
        added={added}
        saved={saved}
      />
    </article>
  );
}

export function ProductMini({ product }) {
  if (!product) return null;
  const trend = getCatalogTrend(product);
  const delta = Number(trend.delta) || 0;
  const deltaClass = delta < 0 ? "delta-down" : delta > 0 ? "delta-up" : "delta-flat";
  const deltaText =
    delta === 0
      ? "No change"
      : `${delta < 0 ? "Dropped" : "Rose"} ${money(Math.abs(delta))}`;

  return (
    <Link className="mini-card" to={`/products/${product.id}`}>
      <ProductMedia product={product} className="mini-media" />
      <p className="mini-name">{product.name}</p>
      <PriceTag value={product.currentPrice} />
      <span className={`delta ${deltaClass}`} title="30-day sample trend">
        {deltaText}
      </span>
    </Link>
  );
}
