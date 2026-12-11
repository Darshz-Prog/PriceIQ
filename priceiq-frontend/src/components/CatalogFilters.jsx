import { Link } from "react-router-dom";
import { number } from "./UI";

function priceRange(facets) {
  if (!facets || facets.minPrice == null || facets.maxPrice == null) return null;
  const min = Math.floor(Number(facets.minPrice));
  const max = Math.ceil(Number(facets.maxPrice));
  if (!Number.isFinite(min) || !Number.isFinite(max)) return null;
  return {
    min,
    max: Math.max(min, max),
    step: Math.max(1, Math.round(Math.max(1, max - min) / 100)),
  };
}

export function CatalogFilters({
  facets,
  facetsError,
  category,
  brands,
  inStock,
  priceDraft,
  setPriceDraft,
  onCategory,
  onBrand,
  onStock,
  onClear,
}) {
  const range = priceRange(facets);
  const minValue = priceDraft.min === "" ? range?.min ?? 0 : Number(priceDraft.min);
  const maxValue = priceDraft.max === "" ? range?.max ?? 0 : Number(priceDraft.max);

  return (
    <div className="filter-sidebar">
      <div className="filter-head">
        <h2>Filters</h2>
        <button type="button" className="text-link" onClick={onClear}>
          Clear all
        </button>
      </div>

      {facetsError && (
        <p className="small muted filter-error">
          {facetsError.status === 401 ? (
            <>
              Filters need a signed-in session. <Link to="/login">Sign in</Link> to narrow the catalog.
            </>
          ) : (
            "Filters could not load. Products still show without them."
          )}
        </p>
      )}

      <section className="filter-group">
        <h3>Category</h3>
        <ul className="category-list">
          <li>
            <button
              type="button"
              className={!category ? "is-active" : ""}
              aria-pressed={!category}
              onClick={() => onCategory("")}
            >
              All categories
              {facets?.totalProducts != null && <span>{number(facets.totalProducts)}</span>}
            </button>
          </li>
          {(facets?.categories || []).map((item) => (
            <li key={item.value}>
              <button
                type="button"
                className={category === item.value ? "is-active" : ""}
                aria-pressed={category === item.value}
                onClick={() => onCategory(item.value)}
              >
                {item.value}
                <span>{number(item.count)}</span>
              </button>
            </li>
          ))}
        </ul>
      </section>

      <section className="filter-group">
        <fieldset>
          <legend>Brand</legend>
          {facets?.brands?.length ? (
            <div className="checkbox-list">
              {facets.brands.map((item) => (
                <label className="checkbox-row" key={item.value}>
                  <input
                    type="checkbox"
                    checked={brands.includes(item.value)}
                    onChange={() => onBrand(item.value)}
                  />
                  <span>{item.value}</span>
                  <span className="count">{number(item.count)}</span>
                </label>
              ))}
            </div>
          ) : (
            <p className="small muted">Brand counts appear with the catalog.</p>
          )}
        </fieldset>
      </section>

      <section className="filter-group">
        <h3>Price</h3>
        {range ? (
          <>
            <div className="price-sliders">
              <label>
                <span className="small muted">Minimum</span>
                <input
                  type="range"
                  min={range.min}
                  max={range.max}
                  step={range.step}
                  value={Math.min(Math.max(minValue, range.min), maxValue)}
                  onChange={(event) =>
                    setPriceDraft((current) => ({
                      ...current,
                      min: String(Math.min(Number(event.target.value), maxValue)),
                    }))
                  }
                />
              </label>
              <label>
                <span className="small muted">Maximum</span>
                <input
                  type="range"
                  min={range.min}
                  max={range.max}
                  step={range.step}
                  value={Math.max(Math.min(maxValue, range.max), minValue)}
                  onChange={(event) =>
                    setPriceDraft((current) => ({
                      ...current,
                      max: String(Math.max(Number(event.target.value), minValue)),
                    }))
                  }
                />
              </label>
            </div>
            <div className="price-fields">
              <label>
                <span>Min ₹</span>
                <input
                  type="number"
                  min={range.min}
                  max={range.max}
                  value={priceDraft.min}
                  placeholder={String(range.min)}
                  onChange={(event) =>
                    setPriceDraft((current) => ({ ...current, min: event.target.value }))
                  }
                />
              </label>
              <label>
                <span>Max ₹</span>
                <input
                  type="number"
                  min={range.min}
                  max={range.max}
                  value={priceDraft.max}
                  placeholder={String(range.max)}
                  onChange={(event) =>
                    setPriceDraft((current) => ({ ...current, max: event.target.value }))
                  }
                />
              </label>
            </div>
          </>
        ) : (
          <p className="small muted">The price range appears once the catalog loads.</p>
        )}
      </section>

      <label className="switch-row">
        <input
          type="checkbox"
          checked={inStock}
          onChange={(event) => onStock(event.target.checked)}
        />
        <span>In stock only</span>
      </label>
    </div>
  );
}
