import React, { useState } from 'react';
import { api, setToken } from '../services/api';

interface Props {
  onAuth: (user: { email: string; fullName: string }) => void;
}

export default function AuthPage({ onAuth }: Props) {
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setLoading(true);
    try {
      const resp = mode === 'login'
        ? await api.login({ email, password })
        : await api.register({ fullName, email, password });
      setToken(resp.token);
      localStorage.setItem('opsagent_user', JSON.stringify({ email: resp.email, fullName: resp.fullName }));
      onAuth({ email: resp.email, fullName: resp.fullName });
    } catch (err: any) {
      setError(err.message || 'Authentication failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth-screen">
      <div className="auth-card">
        <div className="row" style={{ marginBottom: 18 }}>
          <div className="brand-dot" style={{ width: 34, height: 34, fontSize: 16 }}>O</div>
          <div>
            <div style={{ fontWeight: 800, fontSize: 18 }}>OpsAgent Platform</div>
            <div style={{ fontSize: 12, color: 'var(--muted)' }}>Agentic AI Customer Operations</div>
          </div>
        </div>

        <h2 style={{ margin: '0 0 6px', fontSize: 20 }}>
          {mode === 'login' ? 'Sign in to your dashboard' : 'Create your owner account'}
        </h2>
        <p style={{ margin: '0 0 20px', color: 'var(--muted)', fontSize: 13 }}>
          Manage rooms, bookings, RAG knowledge, conversations, and AI approvals.
        </p>

        {error && <div className="alert alert-error">{error}</div>}

        <form onSubmit={submit}>
          {mode === 'register' && (
            <div className="field">
              <label>Full Name</label>
              <input value={fullName} onChange={(e) => setFullName(e.target.value)} placeholder="Kishan Kumar" required />
            </div>
          )}
          <div className="field">
            <label>Email Address</label>
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="owner@hotel.com" required />
          </div>
          <div className="field">
            <label>Password</label>
            <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="••••••••" minLength={8} required />
          </div>
          <button className="btn btn-primary" style={{ width: '100%', padding: 11, marginTop: 6 }} disabled={loading}>
            {loading ? 'Please wait...' : mode === 'login' ? 'Sign In' : 'Create Account'}
          </button>
        </form>

        <div style={{ marginTop: 18, textAlign: 'center', fontSize: 13, color: 'var(--muted)' }}>
          {mode === 'login' ? "Don't have an account? " : 'Already have an account? '}
          <button
            type="button"
            onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(''); }}
            style={{ background: 'none', border: 0, color: 'var(--primary)', fontWeight: 700, padding: 0 }}
          >
            {mode === 'login' ? 'Register' : 'Sign in'}
          </button>
        </div>
      </div>
    </div>
  );
}
