import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { apiRoutes, normalizeApiError } from "../api/client";
import { useAuth } from "../context/AuthContext";
import { Button, Field, Notice } from "../components/UI";

function AuthShell({ title, description, children, footer }) {
  return (
    <div className="auth-wrap">
      <div className="auth-card">
        <h1>{title}</h1>
        <p className="lede">{description}</p>
        {children}
        {footer && <p className="auth-foot">{footer}</p>}
      </div>
    </div>
  );
}

export function LoginPage() {
  const { signIn } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState({ email: "", password: "" });
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const response = await apiRoutes.login(form);
      signIn(response.data);
      navigate("/");
    } catch (requestError) {
      setError(normalizeApiError(requestError, "Signing in"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthShell
      title="Sign in"
      description="Use your PriceIQ account to see your cart, saved products, and recommendations."
      footer={
        <>
          No account yet? <Link to="/register">Create one</Link>.
        </>
      }
    >
      {error && <Notice error={error} />}
      <form className="auth-form" onSubmit={submit}>
        <Field
          label="Email"
          type="email"
          autoComplete="email"
          required
          value={form.email}
          onChange={(event) => setForm({ ...form, email: event.target.value })}
        />
        <Field
          label="Password"
          type="password"
          autoComplete="current-password"
          required
          value={form.password}
          onChange={(event) => setForm({ ...form, password: event.target.value })}
        />
        <Button type="submit" className="btn-block" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </Button>
      </form>
      <p className="small muted" style={{ marginTop: 12 }}>
        Sign-in needs the backend running at the configured API address. If it fails, check the server and try again.
      </p>
    </AuthShell>
  );
}

export function RegisterPage() {
  const { signIn } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState({
    firstName: "",
    lastName: "",
    email: "",
    password: "",
    phoneNumber: "",
  });
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const response = await apiRoutes.register(form);
      if (response.data?.accessToken) {
        signIn(response.data);
        navigate("/");
      } else {
        navigate("/login");
      }
    } catch (requestError) {
      setError(normalizeApiError(requestError, "Creating your account"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthShell
      title="Create an account"
      description="An account keeps your cart, saved products, reviews, and order history."
      footer={
        <>
          Already registered? <Link to="/login">Sign in</Link>.
        </>
      }
    >
      {error && <Notice error={error} />}
      <form className="auth-form" onSubmit={submit}>
        <div className="field-row">
          <Field
            label="First name"
            required
            value={form.firstName}
            onChange={(event) => setForm({ ...form, firstName: event.target.value })}
          />
          <Field
            label="Last name"
            required
            value={form.lastName}
            onChange={(event) => setForm({ ...form, lastName: event.target.value })}
          />
        </div>
        <Field
          label="Email"
          type="email"
          autoComplete="email"
          required
          value={form.email}
          onChange={(event) => setForm({ ...form, email: event.target.value })}
        />
        <Field
          label="Password"
          type="password"
          autoComplete="new-password"
          minLength={6}
          required
          helper="Use at least 6 characters."
          value={form.password}
          onChange={(event) => setForm({ ...form, password: event.target.value })}
        />
        <Field
          label="Phone number (optional)"
          type="tel"
          value={form.phoneNumber}
          onChange={(event) => setForm({ ...form, phoneNumber: event.target.value })}
        />
        <Button type="submit" className="btn-block" disabled={busy}>
          {busy ? "Creating account…" : "Create account"}
        </Button>
      </form>
    </AuthShell>
  );
}
