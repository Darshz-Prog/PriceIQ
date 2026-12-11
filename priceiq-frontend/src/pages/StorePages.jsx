import { Fragment, useEffect, useRef, useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { apiRoutes, normalizeApiError, notifyCartChanged } from "../api/client";
import { useAuth } from "../context/AuthContext";
import { ProductCard, ProductListRow, ProductMini } from "../components/ProductRow";
import { CatalogFilters } from "../components/CatalogFilters";
import { PriceHistoryChart } from "../components/Sparkline";
import {
  Button,
  Delta,
  Empty,
  LinkButton,
  Loading,
  Notice,
  PageTitle,
  PriceTag,
  RatingStars,
  SectionHead,
  formatDate,
  money,
  number,
} from "../components/UI";
import {
  categoryTint,
  imageAlt,
  initials,
  isSoldOut,
  primaryImage,
} from "../lib/products";

const PAGE_SIZE = 12;

const SORT_OPTIONS = [
  { value: "createdAt:desc", label: "Newest first" },
  { value: "currentPrice:desc", label: "Price, high to low" },
  { value: "currentPrice:asc", label: "Price, low to high" },
  { value: "name:asc", label: "Name, A to Z" },
  { value: "averageRating:desc", label: "Rating, high to low" },
];

function setOrDelete(params, key, value) {
  if (value === "" || value === null || value === undefined) {
    params.delete(key);
  } else {
    params.set(key, String(value));
  }
}

function parseBrands(params) {
  return params
    .getAll("brand")
    .flatMap((value) => value.split(","))
    .map((value) => value.trim())
    .filter(Boolean);
}

function changeFromHistory(history, currentPrice) {
  const events = (history || [])
    .filter((event) => event?.createdAt && Number.isFinite(Number(event.oldPrice)))
    .map((event) => ({ ...event, time: new Date(event.createdAt).getTime() }))
    .filter((event) => Number.isFinite(event.time))
    .sort((a, b) => a.time - b.time);
  if (events.length === 0) return null;

  const windowStart = Date.now() - 30 * 24 * 60 * 60 * 1000;
  const recent = events.filter((event) => event.time >= windowStart);
  const baseline = recent.length ? recent[0].oldPrice : events[0].oldPrice;
  const value = Number(currentPrice) - Number(baseline);
  return {
    value,
    pct: Number(baseline) ? (value / Number(baseline)) * 100 : null,
    period: recent.length ? "30 days" : null,
  };
}

function ResultsToolbar({
  loading,
  count,
  total,
  sortValue,
  onSort,
  view,
  onView,
  showSort = true,
}) {
  return (
    <div className="results-toolbar">
      <p className="results-count" aria-live="polite">
        {loading
          ? "Loading products…"
          : `${number(count)} of ${number(total)} products`}
      </p>
      <div className="results-controls">
        {showSort && (
          <label className="sort-control">
            <span>Sort</span>
            <select value={sortValue} onChange={(event) => onSort(event.target.value)}>
              {SORT_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
        )}
        <div className="view-toggle" role="group" aria-label="Result layout">
          <button
            type="button"
            className={view === "grid" ? "is-active" : ""}
            aria-pressed={view === "grid"}
            onClick={() => onView("grid")}
          >
            Grid
          </button>
          <button
            type="button"
            className={view === "list" ? "is-active" : ""}
            aria-pressed={view === "list"}
            onClick={() => onView("list")}
          >
            List
          </button>
        </div>
      </div>
    </div>
  );
}

function Pagination({ page, totalPages, onChange }) {
  if (totalPages <= 1) return null;
  const start = Math.max(0, Math.min(page - 2, totalPages - 5));
  const end = Math.min(totalPages, start + 5);
  const pages = [];
  for (let index = start; index < end; index += 1) pages.push(index);

  return (
    <nav className="pagination" aria-label="Pagination">
      <Button variant="secondary" disabled={page <= 0} onClick={() => onChange(page - 1)}>
        Previous
      </Button>
      {start > 0 && (
        <>
          <button type="button" className="page-btn" onClick={() => onChange(0)}>
            1
          </button>
          {start > 1 && <span aria-hidden="true">…</span>}
        </>
      )}
      {pages.map((value) => (
        <button
          type="button"
          key={value}
          className={`page-btn ${value === page ? "is-active" : ""}`}
          aria-current={value === page ? "page" : undefined}
          onClick={() => onChange(value)}
        >
          {value + 1}
        </button>
      ))}
      {end < totalPages && (
        <>
          {end < totalPages - 1 && <span aria-hidden="true">…</span>}
          <button type="button" className="page-btn" onClick={() => onChange(totalPages - 1)}>
            {totalPages}
          </button>
        </>
      )}
      <Button
        variant="secondary"
        disabled={page + 1 >= totalPages}
        onClick={() => onChange(page + 1)}
      >
        Next
      </Button>
    </nav>
  );
}

export function ProductsPage({ searchMode = false, feedMode = false }) {
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();

  const page = Math.max(0, Number(params.get("page") || 0));
  const keyword = params.get("keyword") || "";
  const category = params.get("category") || "";
  const brands = parseBrands(params);
  const minPrice = params.get("minPrice") || "";
  const maxPrice = params.get("maxPrice") || "";
  const inStock = params.get("inStock") === "true";
  const sortBy = params.get("sortBy") || "createdAt";
  const sortDirection = params.get("sortDirection") || "desc";
  const view = params.get("view") === "list" ? "list" : "grid";

  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [facets, setFacets] = useState(null);
  const [facetsError, setFacetsError] = useState(null);
  const [feedback, setFeedback] = useState(null);
  const [busyId, setBusyId] = useState(null);
  const [addedId, setAddedId] = useState(null);
  const [savedIds, setSavedIds] = useState([]);
  const [priceDraft, setPriceDraft] = useState({ min: minPrice, max: maxPrice });
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);

  const filtersButtonRef = useRef(null);
  const sheetCloseRef = useRef(null);
  const addedTimer = useRef(null);

  useEffect(() => {
    return () => {
      if (addedTimer.current) window.clearTimeout(addedTimer.current);
    };
  }, []);

  useEffect(() => {
    if (feedMode) return;
    let alive = true;
    setFacets(null);
    setFacetsError(null);
    apiRoutes
      .facets()
      .then((response) => {
        if (alive) setFacets(response.data);
      })
      .catch((requestError) => {
        if (alive) setFacetsError(normalizeApiError(requestError, "Loading filters"));
      });
    return () => {
      alive = false;
    };
  }, [feedMode, user?.userId, reloadKey]);

  useEffect(() => {
    if (!user) {
      setSavedIds([]);
      return;
    }
    let alive = true;
    apiRoutes
      .wishlist()
      .then((response) => {
        if (!alive) return;
        const items = Array.isArray(response.data) ? response.data : [];
        setSavedIds(items.map((item) => Number(item.productId)));
      })
      .catch(() => {});
    return () => {
      alive = false;
    };
  }, [user?.userId]);

  useEffect(() => {
    setPriceDraft({ min: minPrice, max: maxPrice });
  }, [minPrice, maxPrice]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (
        (priceDraft.min || "") === (minPrice || "") &&
        (priceDraft.max || "") === (maxPrice || "")
      ) {
        return;
      }
      setParams((previous) => {
        const next = new URLSearchParams(previous);
        setOrDelete(next, "minPrice", priceDraft.min);
        setOrDelete(next, "maxPrice", priceDraft.max);
        next.set("page", "0");
        return next;
      });
    }, 300);
    return () => window.clearTimeout(timer);
  }, [priceDraft.min, priceDraft.max, minPrice, maxPrice, setParams]);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError(null);

    async function load() {
      try {
        if (feedMode) {
          const response = user
            ? await apiRoutes.feed()
            : await apiRoutes.trendingRecommendations(12);
          if (!alive) return;
          const list = Array.isArray(response.data) ? response.data : [];
          setData({
            content: list,
            totalElements: list.length,
            totalPages: 1,
            number: 0,
            preview: !user,
          });
          return;
        }

        if (searchMode && !keyword.trim()) {
          if (alive) setData({ content: [], totalElements: 0, totalPages: 1, number: 0 });
          return;
        }

        const request = {
          page,
          size: PAGE_SIZE,
          ...(category ? { category } : {}),
          ...(brands.length ? { brand: brands.join(",") } : {}),
          ...(minPrice ? { minPrice } : {}),
          ...(maxPrice ? { maxPrice } : {}),
          ...(inStock ? { inStock: true } : {}),
          ...(sortBy !== "createdAt" ? { sortBy } : {}),
          ...(sortDirection !== "desc" ? { sortDirection } : {}),
        };

        const response = searchMode
          ? await apiRoutes.searchProducts({ keyword, ...request })
          : await apiRoutes.products(request);
        if (alive) setData(response.data);
      } catch (requestError) {
        if (alive) {
          setError(
            normalizeApiError(
              requestError,
              searchMode ? "Searching products" : "Loading products",
            ),
          );
        }
      } finally {
        if (alive) setLoading(false);
      }
    }

    load();
    return () => {
      alive = false;
    };
  }, [
    page,
    keyword,
    searchMode,
    feedMode,
    user?.userId,
    category,
    brands.join("|"),
    minPrice,
    maxPrice,
    inStock,
    sortBy,
    sortDirection,
    reloadKey,
  ]);

  useEffect(() => {
    if (!filtersOpen) return undefined;
    const previous = document.activeElement;
    sheetCloseRef.current?.focus();
    const onKey = (event) => {
      if (event.key === "Escape") setFiltersOpen(false);
    };
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.body.style.overflow = overflow;
      if (previous instanceof HTMLElement) previous.focus();
    };
  }, [filtersOpen]);

  function updateParams(mutator, { resetPage = true } = {}) {
    setParams((previous) => {
      const next = new URLSearchParams(previous);
      mutator(next);
      if (resetPage) next.set("page", "0");
      return next;
    });
  }

  function chooseCategory(value) {
    updateParams((next) => setOrDelete(next, "category", value === category ? "" : value));
  }

  function toggleBrand(value) {
    const nextBrands = brands.includes(value)
      ? brands.filter((brand) => brand !== value)
      : [...brands, value];
    updateParams((next) => {
      next.delete("brand");
      nextBrands.forEach((brand) => next.append("brand", brand));
    });
  }

  function toggleStock(value) {
    updateParams((next) => setOrDelete(next, "inStock", value ? "true" : ""));
  }

  function changeSort(value) {
    const [property, direction] = value.split(":");
    updateParams((next) => {
      if (property === "createdAt" && direction === "desc") {
        next.delete("sortBy");
        next.delete("sortDirection");
      } else {
        next.set("sortBy", property);
        if (direction && direction !== "desc") next.set("sortDirection", direction);
        else next.delete("sortDirection");
      }
    });
  }

  function changeView(value) {
    updateParams((next) => next.set("view", value), { resetPage: false });
  }

  function clearAll() {
    updateParams((next) => {
      [
        "category",
        "brand",
        "minPrice",
        "maxPrice",
        "inStock",
        "sortBy",
        "sortDirection",
      ].forEach((key) => next.delete(key));
    });
  }

  function goToPage(target) {
    updateParams((next) => next.set("page", String(target)), { resetPage: false });
  }

  async function addCart(product) {
    if (!user) {
      setFeedback({ info: "Sign in to add this item to your cart." });
      return;
    }
    setBusyId(product.id);
    setFeedback(null);
    try {
      await apiRoutes.addToCart({ productId: product.id, quantity: 1 });
      notifyCartChanged();
      setAddedId(product.id);
      if (addedTimer.current) window.clearTimeout(addedTimer.current);
      addedTimer.current = window.setTimeout(() => setAddedId(null), 2000);
      setFeedback({ success: `${product.name} was added to your cart.` });
    } catch (requestError) {
      setFeedback({ error: normalizeApiError(requestError, "Adding this item to the cart") });
    } finally {
      setBusyId(null);
    }
  }

  async function saveProduct(product) {
    if (!user) {
      setFeedback({ info: "Sign in to save products to your list." });
      return;
    }
    const alreadySaved = savedIds.includes(Number(product.id));
    setFeedback(null);
    try {
      if (alreadySaved) {
        await apiRoutes.removeWishlist(product.id);
        setSavedIds((current) => current.filter((id) => id !== Number(product.id)));
        setFeedback({ success: `${product.name} was removed from your saved list.` });
      } else {
        await apiRoutes.addWishlist({ productId: product.id });
        setSavedIds((current) => [...current, Number(product.id)]);
        setFeedback({ success: `${product.name} was saved.` });
      }
    } catch (requestError) {
      setFeedback({
        error: normalizeApiError(
          requestError,
          alreadySaved ? "Removing this product" : "Saving this product",
        ),
      });
    }
  }

  const products = Array.isArray(data) ? data : data?.content || [];
  const totalElements = Array.isArray(data) ? data.length : data?.totalElements ?? products.length;
  const totalPages = data?.totalPages ?? 1;
  const currentPage = data?.number ?? page;

  const title = searchMode
    ? keyword.trim()
      ? `Results for “${keyword}”`
      : "Search"
    : feedMode
      ? "For you"
      : "Catalog";
  const description = searchMode
    ? keyword.trim()
      ? "Products that match your search. The filters narrow the same result set."
      : "Type a keyword in the search field above to see products."
    : feedMode
      ? user
        ? "Ranked from your stored recommendations. Cold-start accounts fall back to trending."
        : "Showing trending products while you are signed out. Sign in for a feed based on your activity."
      : "Browse every product. Narrow by category, brand, price, and stock.";

  const activeChips = [];
  if (category) {
    activeChips.push({
      key: "category",
      label: `Category: ${category}`,
      remove: () => updateParams((next) => next.delete("category")),
    });
  }
  brands.forEach((brand) => {
    activeChips.push({
      key: `brand-${brand}`,
      label: `Brand: ${brand}`,
      remove: () => toggleBrand(brand),
    });
  });
  if (minPrice || maxPrice) {
    activeChips.push({
      key: "price",
      label: `Price: ${minPrice ? money(minPrice) : "Any"} to ${maxPrice ? money(maxPrice) : "Any"}`,
      remove: () =>
        updateParams((next) => {
          next.delete("minPrice");
          next.delete("maxPrice");
        }),
    });
  }
  if (inStock) {
    activeChips.push({
      key: "inStock",
      label: "In stock only",
      remove: () => updateParams((next) => next.delete("inStock")),
    });
  }

  const filters = (
    <CatalogFilters
      facets={facets}
      facetsError={facetsError}
      category={category}
      brands={brands}
      inStock={inStock}
      priceDraft={priceDraft}
      setPriceDraft={setPriceDraft}
      onCategory={chooseCategory}
      onBrand={toggleBrand}
      onStock={toggleStock}
      onClear={clearAll}
    />
  );

  const results = error ? (
    <Notice
      error={error}
      action={
        error.status === 401 ? (
          <LinkButton to="/login" variant="secondary">
            Sign in
          </LinkButton>
        ) : (
          <Button
            type="button"
            variant="secondary"
            onClick={() => setReloadKey((value) => value + 1)}
          >
            Retry
          </Button>
        )
      }
    />
  ) : loading ? (
    <Loading label={searchMode ? "Searching products…" : "Loading products…"} />
  ) : products.length === 0 ? (
    <Empty
      title={
        searchMode
          ? keyword.trim()
            ? "No products matched that search"
            : "Enter a search term"
          : "No products to show"
      }
      detail={
        searchMode
          ? keyword.trim()
            ? "Try a shorter keyword, remove a filter, or clear all filters."
            : "Use Search in the header to look up a product name or brand."
          : feedMode
            ? user
              ? "Your feed is empty. Browse the catalog and check again later."
              : "Trending returned nothing. Sign in and check again."
            : "Clear the filters and retry. If this stays empty, the catalog may have no matching products."
      }
      action={
        searchMode && !keyword.trim() ? null : activeChips.length > 0 ? (
          <Button type="button" variant="secondary" onClick={clearAll}>
            Clear filters
          </Button>
        ) : !user ? (
          <LinkButton to="/login" variant="secondary">
            Sign in
          </LinkButton>
        ) : (
          <LinkButton to="/" variant="secondary">
            Browse catalog
          </LinkButton>
        )
      }
    />
  ) : view === "grid" ? (
    <div className="product-grid">
      {products.map((product) => (
        <ProductCard
          key={product.id}
          product={product}
          onAdd={addCart}
          onSave={saveProduct}
          busy={busyId === product.id}
          added={addedId === product.id}
          saved={savedIds.includes(Number(product.id))}
        />
      ))}
    </div>
  ) : (
    <div className="product-list">
      {products.map((product) => (
        <ProductListRow
          key={product.id}
          product={product}
          onAdd={addCart}
          onSave={saveProduct}
          busy={busyId === product.id}
          added={addedId === product.id}
          saved={savedIds.includes(Number(product.id))}
        />
      ))}
    </div>
  );

  return (
    <>
      <PageTitle title={title} description={description} />
      <p className="small muted page-note">
        Price trends are sample data until price history is live.
      </p>

      {feedback && (
        <Notice
          error={feedback.error}
          success={feedback.success}
          info={feedback.info}
          onDismiss={() => setFeedback(null)}
        />
      )}

      {feedMode ? (
        <>
          {data?.preview && <p className="small muted page-note">Not personalized.</p>}
          <ResultsToolbar
            loading={loading}
            count={products.length}
            total={totalElements}
            sortValue={`${sortBy}:${sortDirection}`}
            onSort={changeSort}
            view={view}
            onView={changeView}
            showSort={false}
          />
          {results}
        </>
      ) : (
        <>
          <div className="mobile-filter-row">
            <button
              type="button"
              className="btn"
              ref={filtersButtonRef}
              onClick={() => setFiltersOpen(true)}
              aria-haspopup="dialog"
            >
              Filters
              {activeChips.length > 0 ? ` (${activeChips.length})` : ""}
            </button>
          </div>

          <div className="catalog-layout">
            <div className="catalog-sidebar">{filters}</div>

            <div className="catalog-results">
              {activeChips.length > 0 && (
                <div className="active-filters">
                  <span className="small muted">Active filters</span>
                  {activeChips.map((chip) => (
                    <button
                      type="button"
                      key={chip.key}
                      className="chip"
                      onClick={chip.remove}
                    >
                      {chip.label}
                      <span aria-hidden="true">×</span>
                      <span className="visually-hidden">Remove filter</span>
                    </button>
                  ))}
                  <button type="button" className="text-link" onClick={clearAll}>
                    Clear all
                  </button>
                </div>
              )}

              <ResultsToolbar
                loading={loading}
                count={products.length}
                total={totalElements}
                sortValue={`${sortBy}:${sortDirection}`}
                onSort={changeSort}
                view={view}
                onView={changeView}
              />

              {results}

              <Pagination page={currentPage} totalPages={totalPages} onChange={goToPage} />
            </div>
          </div>

          {filtersOpen && (
            <div className="sheet-backdrop" onMouseDown={() => setFiltersOpen(false)}>
              <div
                className="filter-sheet"
                role="dialog"
                aria-modal="true"
                aria-labelledby="filters-title"
                onMouseDown={(event) => event.stopPropagation()}
              >
                <div className="sheet-head">
                  <h2 id="filters-title">Filters</h2>
                  <button
                    type="button"
                    className="btn btn-sm"
                    ref={sheetCloseRef}
                    onClick={() => setFiltersOpen(false)}
                  >
                    Done
                  </button>
                </div>
                <div className="sheet-body">{filters}</div>
              </div>
            </div>
          )}
        </>
      )}
    </>
  );
}

export function ProductDetailPage() {
  const { id } = useParams();
  const { user } = useAuth();

  const [product, setProduct] = useState(null);
  const [productLoading, setProductLoading] = useState(true);
  const [productError, setProductError] = useState(null);

  const [history, setHistory] = useState([]);
  const [historyError, setHistoryError] = useState(null);
  const [historyReload, setHistoryReload] = useState(0);

  const [reviews, setReviews] = useState([]);
  const [reviewsError, setReviewsError] = useState(null);
  const [reviewsAuth, setReviewsAuth] = useState(false);
  const [reviewsReload, setReviewsReload] = useState(0);

  const [similar, setSimilar] = useState([]);
  const [similarError, setSimilarError] = useState(null);
  const [fbt, setFbt] = useState([]);
  const [fbtError, setFbtError] = useState(null);
  const [relatedReload, setRelatedReload] = useState(0);

  const [selectedImage, setSelectedImage] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [feedback, setFeedback] = useState(null);
  const [added, setAdded] = useState(false);
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);

  const [bundleSelection, setBundleSelection] = useState({});
  const [bundleBusy, setBundleBusy] = useState(false);
  const [bundleAdded, setBundleAdded] = useState(false);

  const [rating, setRating] = useState(5);
  const [comment, setComment] = useState("");
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!id || !/^\d+$/.test(id)) {
      setProductError({
        title: "Invalid product link",
        message: "The product address does not contain a numeric id. Return to the catalog and pick a product.",
      });
      setProductLoading(false);
      return undefined;
    }

    let alive = true;
    setProductLoading(true);
    setProductError(null);

    // GET /products/{id} also records the PRODUCT_VIEW event server-side.
    apiRoutes
      .product(id)
      .then((response) => {
        if (!alive) return;
        setProduct(response.data);
        setSelectedImage(primaryImage(response.data));
        setQuantity(1);
        setAdded(false);
      })
      .catch((requestError) => {
        if (alive) setProductError(normalizeApiError(requestError, "Loading this product"));
      })
      .finally(() => {
        if (alive) setProductLoading(false);
      });

    return () => {
      alive = false;
    };
  }, [id]);

  useEffect(() => {
    if (!id || !/^\d+$/.test(id)) return undefined;
    let alive = true;
    setHistoryError(null);
    apiRoutes
      .priceHistory(id)
      .then((response) => {
        if (alive) setHistory(Array.isArray(response.data) ? response.data : []);
      })
      .catch((requestError) => {
        if (!alive) return;
        setHistory([]);
        setHistoryError(normalizeApiError(requestError, "Loading price history"));
      });
    return () => {
      alive = false;
    };
  }, [id, historyReload]);

  useEffect(() => {
    if (!id || !/^\d+$/.test(id)) return undefined;
    let alive = true;
    setReviewsError(null);
    apiRoutes
      .reviews(id)
      .then((response) => {
        if (!alive) return;
        setReviews(Array.isArray(response.data) ? response.data : []);
        setReviewsAuth(false);
      })
      .catch((requestError) => {
        if (!alive) return;
        setReviews([]);
        setReviewsAuth(requestError?.response?.status === 401);
        setReviewsError(normalizeApiError(requestError, "Loading reviews"));
      });
    return () => {
      alive = false;
    };
  }, [id, user?.userId, reviewsReload]);

  useEffect(() => {
    if (!id || !/^\d+$/.test(id)) return undefined;
    let alive = true;
    setSimilarError(null);
    setFbtError(null);

    apiRoutes
      .similarProducts(id, 12)
      .then((response) => {
        if (alive) setSimilar(Array.isArray(response.data) ? response.data : []);
      })
      .catch((requestError) => {
        if (!alive) return;
        setSimilar([]);
        setSimilarError(normalizeApiError(requestError, "Loading similar products"));
      });

    apiRoutes
      .fbt(id, 3)
      .then((response) => {
        if (alive) setFbt(Array.isArray(response.data) ? response.data : []);
      })
      .catch((requestError) => {
        if (!alive) return;
        setFbt([]);
        setFbtError(normalizeApiError(requestError, "Loading frequently bought together"));
      });

    return () => {
      alive = false;
    };
  }, [id, relatedReload]);

  useEffect(() => {
    if (!user) {
      setSaved(false);
      return;
    }
    let alive = true;
    apiRoutes
      .wishlist()
      .then((response) => {
        if (!alive) return;
        const items = Array.isArray(response.data) ? response.data : [];
        setSaved(items.some((item) => Number(item.productId) === Number(id)));
      })
      .catch(() => {});
    return () => {
      alive = false;
    };
  }, [user?.userId, id]);

  useEffect(() => {
    if (!product) {
      setBundleSelection({});
      return;
    }
    const next = { [product.id]: true };
    fbt.slice(0, 3).forEach((item) => {
      next[item.id] = true;
    });
    setBundleSelection(next);
  }, [product?.id, fbt]);

  async function addMain() {
    if (!user) {
      setFeedback({ info: "Sign in to add this item to your cart." });
      return;
    }
    setBusy(true);
    setFeedback(null);
    try {
      await apiRoutes.addToCart({ productId: product.id, quantity });
      notifyCartChanged();
      setAdded(true);
      setFeedback({
        success: `${quantity} × ${product.name} was added to your cart.`,
      });
    } catch (requestError) {
      setFeedback({ error: normalizeApiError(requestError, "Adding this item to the cart") });
    } finally {
      setBusy(false);
    }
  }

  async function saveMain() {
    if (!user) {
      setFeedback({ info: "Sign in to save this product." });
      return;
    }
    setFeedback(null);
    try {
      if (saved) {
        await apiRoutes.removeWishlist(product.id);
        setSaved(false);
        setFeedback({ success: `${product.name} was removed from your saved list.` });
      } else {
        await apiRoutes.addWishlist({ productId: product.id });
        setSaved(true);
        setFeedback({ success: `${product.name} was saved.` });
      }
    } catch (requestError) {
      setFeedback({
        error: normalizeApiError(
          requestError,
          saved ? "Removing this product" : "Saving this product",
        ),
      });
    }
  }

  function toggleBundle(productId) {
    setBundleAdded(false);
    setBundleSelection((current) => ({
      ...current,
      [productId]: !current[productId],
    }));
  }

  const bundleItems = product ? [product, ...fbt.slice(0, 3)] : [];
  const bundleSelected = bundleItems.filter((item) => bundleSelection[item.id]);
  const bundleTotal = bundleSelected.reduce(
    (sum, item) => sum + Number(item.currentPrice || 0),
    0,
  );

  async function addBundle() {
    if (!user) {
      setFeedback({ info: "Sign in to add these items to your cart." });
      return;
    }
    if (bundleSelected.length === 0) return;
    setBundleBusy(true);
    setFeedback(null);
    const results = await Promise.allSettled(
      bundleSelected.map((item) => apiRoutes.addToCart({ productId: item.id, quantity: 1 })),
    );
    const rejected = results.filter((result) => result.status === "rejected");
    const addedCount = results.length - rejected.length;
    if (addedCount > 0) {
      notifyCartChanged();
      setBundleAdded(true);
    }
    if (rejected.length > 0) {
      const normalized = normalizeApiError(
        rejected[0].reason,
        "Adding selected items to the cart",
      );
      setFeedback({
        error: {
          ...normalized,
          message: `${addedCount} of ${results.length} items were added. ${normalized.message}`,
        },
      });
    } else {
      setFeedback({ success: `${addedCount} items were added to your cart.` });
    }
    setBundleBusy(false);
  }

  async function submitReview(event) {
    event.preventDefault();
    if (!user) {
      setFeedback({ info: "Sign in to write a review. Reviews are tied to your account." });
      return;
    }
    setSubmitting(true);
    setFeedback(null);
    try {
      const response = await apiRoutes.createReview({
        userId: user.userId,
        productId: Number(id),
        rating,
        comment: comment.trim() || undefined,
      });
      setReviews((current) => [response.data, ...current]);
      setComment("");
      setFeedback({ success: "Your review was posted." });
    } catch (requestError) {
      setFeedback({ error: normalizeApiError(requestError, "Posting your review") });
    } finally {
      setSubmitting(false);
    }
  }

  if (productLoading) return <Loading label="Loading product…" />;
  if (productError) {
    return (
      <Notice
        error={productError}
        action={
          <LinkButton to="/" variant="secondary">
            Back to catalog
          </LinkButton>
        }
      />
    );
  }
  if (!product) {
    return (
      <Empty
        title="Product not found"
        detail="It may have been removed. Return to the catalog."
      />
    );
  }

  const images = product.images || [];
  const change = changeFromHistory(history, product.currentPrice);
  const soldOut = isSoldOut(product);
  const stock = Math.max(0, Number(product.stockQuantity) || 0);

  return (
    <>
      <nav className="breadcrumb" aria-label="Breadcrumb">
        <Link to="/">Catalog</Link>
        <span aria-hidden="true">/</span>
        {product.category ? (
          <Link to={`/?category=${encodeURIComponent(product.category)}`}>
            {product.category}
          </Link>
        ) : (
          <span>Product</span>
        )}
        <span aria-hidden="true">/</span>
        <span>{product.name}</span>
      </nav>

      {feedback && (
        <Notice
          error={feedback.error}
          success={feedback.success}
          info={feedback.info}
          onDismiss={() => setFeedback(null)}
        />
      )}

      <div className="product-layout">
        <div>
          <div className={`gallery-main ${categoryTint(product.category)}`}>
            {selectedImage ? (
              <img src={selectedImage} alt={imageAlt(product, selectedImage)} />
            ) : (
              <span className="media-initials" aria-hidden="true">
                {initials(product.name)}
              </span>
            )}
          </div>
          {images.length > 1 && (
            <div className="thumbs" aria-label="Product images">
              {images.map((image, index) => (
                <button
                  type="button"
                  key={image.id || index}
                  className={`thumb ${selectedImage === image.imageUrl ? "is-active" : ""}`}
                  onClick={() => setSelectedImage(image.imageUrl)}
                  aria-label={`Show image ${index + 1}`}
                >
                  <img src={image.imageUrl} alt="" />
                </button>
              ))}
            </div>
          )}
        </div>

        <div>
          <p className="small muted">
            {[product.brand, product.category].filter(Boolean).join(" · ") || "Product"}
          </p>
          <h1 className="product-title">{product.name}</h1>
          <div className="product-sub">
            <RatingStars rating={product.averageRating} totalReviews={product.totalReviews} />
            <span> · SKU {product.sku || "not listed"}</span>
          </div>

          <div className="buy-block">
            <div className="price-line">
              <PriceTag value={product.currentPrice} large />
              {Number(product.basePrice) > Number(product.currentPrice) && (
                <span className="price-old">{money(product.basePrice)}</span>
              )}
            </div>
            <p style={{ marginTop: 8 }}>
              {change ? (
                <Delta value={change.value} pct={change.pct} period={change.period} />
              ) : (
                <span className="small muted">No recorded price change yet.</span>
              )}
            </p>

            <div className="product-chart">
              <h2>Price history</h2>
              {historyError ? (
                <Notice
                  error={historyError}
                  action={
                    <button
                      type="button"
                      className="text-link"
                      onClick={() => setHistoryReload((value) => value + 1)}
                    >
                      Retry
                    </button>
                  }
                />
              ) : history.length > 0 ? (
                <PriceHistoryChart
                  history={history}
                  currentPrice={product.currentPrice}
                  animate
                />
              ) : (
                <Notice info="No price changes have been recorded for this product yet." />
              )}
            </div>

            <p className="stock-line">
              {soldOut
                ? "Out of stock. Save it and check back later."
                : stock <= 5
                  ? `Only ${stock} left in stock.`
                  : `In stock. ${stock} available.`}
            </p>

            <div className="buy-actions">
              <div className="qty" aria-label="Quantity">
                <button
                  type="button"
                  aria-label="Decrease quantity"
                  disabled={quantity <= 1}
                  onClick={() => {
                    setAdded(false);
                    setQuantity((value) => Math.max(1, value - 1));
                  }}
                >
                  −
                </button>
                <span className="num">{quantity}</span>
                <button
                  type="button"
                  aria-label="Increase quantity"
                  disabled={soldOut || quantity >= stock}
                  onClick={() => {
                    setAdded(false);
                    setQuantity((value) => Math.min(stock, value + 1));
                  }}
                >
                  +
                </button>
              </div>
              <Button onClick={addMain} disabled={soldOut || busy}>
                {soldOut ? "Out of stock" : added ? "Added to cart" : "Add to cart"}
              </Button>
              <Button onClick={saveMain} variant="secondary">
                {saved ? "Saved" : "Save"}
              </Button>
            </div>
          </div>

          <dl className="meta-list">
            {product.attributes &&
              Object.entries(product.attributes).map(([key, value]) => (
                <div className="meta-row" key={key}>
                  <dt>{key}</dt>
                  <dd>{value}</dd>
                </div>
              ))}
          </dl>
        </div>
      </div>

      {(fbt.length > 0 || fbtError) && (
        <section className="bundle-section" aria-labelledby="fbt-heading">
          <SectionHead title="Frequently bought together" />
          {fbtError ? (
            <Notice
              error={fbtError}
              action={
                <button
                  type="button"
                  className="text-link"
                  onClick={() => setRelatedReload((value) => value + 1)}
                >
                  Retry
                </button>
              }
            />
          ) : (
            <div className="bundle">
              <div className="bundle-items">
                {bundleItems.map((item, index) => (
                  <Fragment key={item.id}>
                    {index > 0 && (
                      <span className="bundle-plus" aria-hidden="true">
                        +
                      </span>
                    )}
                    <label
                      className={`bundle-item ${bundleSelection[item.id] ? "is-selected" : ""}`}
                    >
                      <input
                        type="checkbox"
                        checked={Boolean(bundleSelection[item.id])}
                        disabled={index === 0}
                        onChange={() => toggleBundle(item.id)}
                      />
                      <div className={`bundle-media ${categoryTint(item.category)}`}>
                        {primaryImage(item) ? (
                          <img
                            src={primaryImage(item)}
                            alt={imageAlt(item, primaryImage(item))}
                            loading="lazy"
                          />
                        ) : (
                          <span className="media-initials" aria-hidden="true">
                            {initials(item.name)}
                          </span>
                        )}
                      </div>
                      <span className="bundle-info">
                        <span className="bundle-name">{item.name}</span>
                        <PriceTag value={item.currentPrice} />
                        {index === 0 && <span className="small muted">This item</span>}
                      </span>
                    </label>
                  </Fragment>
                ))}
              </div>
              <div className="bundle-summary">
                <p>
                  Total for {bundleSelected.length}{" "}
                  {bundleSelected.length === 1 ? "item" : "items"}:{" "}
                  <strong className="num">{money(bundleTotal)}</strong>
                </p>
                <Button
                  onClick={addBundle}
                  disabled={bundleBusy || bundleSelected.length === 0}
                >
                  {bundleAdded ? "Added selected items" : "Add selected to cart"}
                </Button>
              </div>
            </div>
          )}
        </section>
      )}

      {(similar.length > 0 || similarError) && (
        <section className="section" aria-labelledby="similar-heading">
          <SectionHead title="Similar products" />
          {similarError ? (
            <Notice
              error={similarError}
              action={
                <button
                  type="button"
                  className="text-link"
                  onClick={() => setRelatedReload((value) => value + 1)}
                >
                  Retry
                </button>
              }
            />
          ) : (
            <>
              <div
                className="similar-rail"
                tabIndex={0}
                aria-label="Similar products, scroll horizontally"
              >
                {similar.map((item) => (
                  <ProductMini key={item.id} product={item} />
                ))}
              </div>
              <p className="small muted page-note">
                Price trends are sample data until price history is live.
              </p>
            </>
          )}
        </section>
      )}

      <section className="section" aria-labelledby="about-heading">
        <h2 id="about-heading">About this product</h2>
        <p className="lede" style={{ marginTop: 10 }}>
          {product.description || "No description was provided for this product."}
        </p>
      </section>

      <section className="section" aria-labelledby="reviews-heading">
        <SectionHead
          title="Reviews"
          aside={<span className="small muted">{reviews.length} shown</span>}
        />
        {reviewsAuth ? (
          <Notice
            info="Reviews require an account session. Sign in to read them."
            action={
              <LinkButton to="/login" variant="secondary">
                Sign in
              </LinkButton>
            }
          />
        ) : reviewsError ? (
          <Notice
            error={reviewsError}
            action={
              <button
                type="button"
                className="text-link"
                onClick={() => setReviewsReload((value) => value + 1)}
              >
                Retry
              </button>
            }
          />
        ) : reviews.length === 0 ? (
          <Empty title="No reviews yet" detail="Be the first to review this product." />
        ) : (
          <div className="review-list">
            {reviews.map((review, index) => (
              <article className="review" key={review.reviewId || index}>
                <div className="review-head">
                  <span>
                    <strong>{review.userName || "Customer"}</strong>
                    {review.verifiedPurchase ? " · Verified purchase" : ""}
                  </span>
                  <span className="small muted">{formatDate(review.createdAt)}</span>
                </div>
                <RatingStars rating={review.rating} />
                <p>{review.comment || "No written comment."}</p>
              </article>
            ))}
          </div>
        )}

        {user ? (
          <form className="panel" style={{ marginTop: 16 }} onSubmit={submitReview}>
            <h3 style={{ fontSize: "1.05rem", fontWeight: 600 }}>Write a review</h3>
            <div style={{ marginTop: 12 }}>
              <span className="field">Rating</span>
              <div className="rating-picker" style={{ marginTop: 4 }}>
                {[1, 2, 3, 4, 5].map((value) => (
                  <button
                    type="button"
                    key={value}
                    className={value === rating ? "is-active" : ""}
                    onClick={() => setRating(value)}
                    aria-label={`${value} out of 5`}
                  >
                    {value}
                  </button>
                ))}
              </div>
            </div>
            <label className="field" style={{ marginTop: 12 }}>
              <span>Comment</span>
              <textarea
                value={comment}
                onChange={(event) => setComment(event.target.value)}
                placeholder="What worked, what did not, and who it suits."
              />
            </label>
            <Button
              type="submit"
              className="btn-block"
              style={{ marginTop: 12 }}
              disabled={submitting}
            >
              {submitting ? "Posting…" : "Post review"}
            </Button>
          </form>
        ) : (
          <Notice
            info="Sign in to write a review. The review request requires your account id."
            action={
              <LinkButton to="/login" variant="secondary">
                Sign in
              </LinkButton>
            }
          />
        )}
      </section>
    </>
  );
}
