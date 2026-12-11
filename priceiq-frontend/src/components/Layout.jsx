import { useEffect, useState } from "react";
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

function Header() {
  const { user, signOut } = useAuth();
  const [keyword, setKeyword] = useState("");
  const [open, setOpen] = useState(false);
  const navigate = useNavigate();
  const cartCount = useCartCount(user);
  const cartLabel =
    cartCount > 0 ? `Cart, ${cartCount} ${cartCount === 1 ? "item" : "items"}` : "Cart";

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
        <Link to="/" className="brand">
          PriceIQ <span>Prices, tracked</span>
        </Link>

        <form className="header-search" onSubmit={submit} role="search">
          <label className="visually-hidden" htmlFor="header-search">
            Search products
          </label>
          <input
            id="header-search"
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
            placeholder="Search products"
            autoComplete="off"
          />
          <button type="submit">Search</button>
        </form>

        <nav className="nav" aria-label="Main">
          <NavLink to="/" end className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
            Catalog
          </NavLink>
          <NavLink to="/recommendations" className={({ isActive }) => `nav-link ${isActive ? "is-active" : ""}`}>
            For you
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
        <Link to="/recommendations" onClick={() => setOpen(false)}>For you</Link>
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
      <main id="main">
        <div className="container">
          <Outlet />
        </div>
      </main>
      <footer className="site-footer">
        <div className="container footer-inner">
          <span>PriceIQ. Prices and recommendations for the products you follow.</span>
          <div className="footer-links">
            <Link to="/">Catalog</Link>
            <Link to="/recommendations">For you</Link>
            <Link to="/cart">Cart</Link>
            <Link to="/wishlist">Saved</Link>
          </div>
        </div>
      </footer>
    </>
  );
}
