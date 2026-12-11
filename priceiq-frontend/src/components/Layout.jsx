import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, useNavigate } from "react-router-dom";
import { apiRoutes } from "../api/client";
import { useAuth } from "../context/AuthContext";

function useCartCount(user) {
  const [count, setCount] = useState(0);

  useEffect(() => {
    let alive = true;

    function refresh() {
      if (!user) {
        setCount(0);
        return;
      }
      apiRoutes
        .cart()
        .then((response) => {
          if (!alive) return;
          const items = response.data?.items || [];
          setCount(items.reduce((sum, item) => sum + (Number(item.quantity) || 0), 0));
        })
        .catch(() => {
          if (alive) setCount(0);
        });
    }

    refresh();
    window.addEventListener("priceiq:cart-changed", refresh);
    window.addEventListener("focus", refresh);
    return () => {
      alive = false;
      window.removeEventListener("priceiq:cart-changed", refresh);
      window.removeEventListener("focus", refresh);
    };
  }, [user?.userId]);

  return count;
}

function LogoMark() {
  return (
    <svg
      className="logo-mark"
      viewBox="0 0 32 32"
      aria-hidden="true"
      focusable="false"
    >
      <rect width="32" height="32" rx="7" fill="var(--ink)" />
      <path
        d="M11 6h8l7 7v12a2.5 2.5 0 0 1-2.5 2.5H11A2.5 2.5 0 0 1 8.5 25V8.5A2.5 2.5 0 0 1 11 6Z"
        fill="var(--tag)"
      />
      <circle cx="13.6" cy="11.2" r="1.6" fill="var(--ink)" />
      <path
        d="M12.2 21.2l3.2-3.2 2.1 2.1 3.6-4.7"
        fill="none"
        stroke="var(--ink)"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function Header() {
  const { user, signOut } = useAuth();
  const [keyword, setKeyword] = useState("");
  const [open, setOpen] = useState(false);
  const navigate = useNavigate();
  const cartCount = useCartCount(user);
  const searchRef = useRef(null);
  const cartLabel =
    cartCount > 0 ? `Cart, ${cartCount} ${cartCount === 1 ? "item" : "items"}` : "Cart";

  useEffect(() => {
    function onKeyDown(event) {
      if (event.key !== "/" || event.metaKey || event.ctrlKey || event.altKey) return;
      const target = event.target;
      const tag = target?.tagName;
      if (
        tag === "INPUT" ||
        tag === "TEXTAREA" ||
        tag === "SELECT" ||
        target?.isContentEditable
      ) {
        return;
      }
      if (!searchRef.current) return;
      event.preventDefault();
      searchRef.current.focus();
      searchRef.current.select?.();
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  function submit(event) {
    event.preventDefault();
    const value = keyword.trim();
    if (!value) return;
    const params = new URLSearchParams({ keyword: value, page: "0", view: "grid" });
    navigate(`/search?${params.toString()}`);
    setOpen(false);
  }

  function endSession() {
    signOut();
    setOpen(false);
    navigate("/login");
  }

  return (
    <header className="site-header">
      <div className="container header-inner">
        <Link to="/" className="brand" aria-label="PriceIQ home">
          <LogoMark />
          <span className="brand-text">PriceIQ</span>
          <span className="tagline">Prices, tracked</span>
        </Link>

        <form className="header-search" onSubmit={submit} role="search">
          <label className="visually-hidden" htmlFor="header-search">
            Search products
          </label>
          <input
            id="header-search"
            ref={searchRef}
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
            placeholder="Search products"
            autoComplete="off"
          />
          <span className="search-hint" aria-hidden="true">/</span>
          <button type="submit">Search</button>
        </form>

        <nav className="nav" aria-label="Main">
          <NavLink to="/" end className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
            Catalog
          </NavLink>
          <NavLink to="/recommendations" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
            Top picks
          </NavLink>
          <NavLink
            to="/cart"
            aria-label={cartLabel}
            className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}
          >
            Cart
            {cartCount > 0 && <span className="cart-count">{cartCount}</span>}
          </NavLink>
          <NavLink to="/wishlist" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
            Saved
          </NavLink>
          {user ? (
            <>
              <NavLink to="/account" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
                {user.firstName || "Account"}
              </NavLink>
              {user.role === "ADMIN" && (
                <NavLink to="/admin" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
                  Admin
                </NavLink>
              )}
              <button type="button" className="nav-signout" onClick={endSession}>
                Sign out
              </button>
            </>
          ) : (
            <NavLink to="/login" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
              Sign in
            </NavLink>
          )}
        </nav>

        <button
          type="button"
          className="mobile-toggle"
          aria-expanded={open}
          aria-controls="mobile-nav"
          onClick={() => setOpen((value) => !value)}
        >
          {open ? "Close" : "Menu"}
        </button>
      </div>

      <div id="mobile-nav" className={`mobile-nav container ${open ? "is-open" : ""}`}>
        <form className="mobile-search" onSubmit={submit} role="search">
          <label className="visually-hidden" htmlFor="mobile-search">
            Search products
          </label>
          <input
            id="mobile-search"
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
            placeholder="Search products"
          />
          <button type="submit">Search</button>
        </form>
        <Link to="/" onClick={() => setOpen(false)}>Catalog</Link>
        <Link to="/recommendations" onClick={() => setOpen(false)}>Top picks</Link>
        <Link to="/cart" onClick={() => setOpen(false)} aria-label={cartLabel}>
          Cart{cartCount > 0 ? ` (${cartCount})` : ""}
        </Link>
        <Link to="/wishlist" onClick={() => setOpen(false)}>Saved</Link>
        {user ? (
          <>
            <Link to="/account" onClick={() => setOpen(false)}>Account</Link>
            {user.role === "ADMIN" && <Link to="/admin" onClick={() => setOpen(false)}>Admin</Link>}
            <button type="button" onClick={endSession}>Sign out</button>
          </>
        ) : (
          <Link to="/login" onClick={() => setOpen(false)}>Sign in</Link>
        )}
      </div>
    </header>
  );
}

export default function Layout() {
  return (
    <>
      <a href="#main" className="skip-link">Skip to content</a>
      <Header />
      <main id="main" tabIndex={-1}>
        <div className="container">
          <Outlet />
        </div>
      </main>
      <footer className="site-footer">
        <div className="container footer-inner">
          <div>
            <span className="footer-sign">Prices, tracked with care.</span>
            <span className="footer-made">PriceIQ · Field edition · Made by hand</span>
          </div>
          <nav className="footer-links" aria-label="Footer">
            <Link to="/">Catalog</Link>
            <Link to="/recommendations">Top picks</Link>
            <Link to="/cart">Cart</Link>
            <Link to="/wishlist">Saved</Link>
          </nav>
        </div>
      </footer>
    </>
  );
}
