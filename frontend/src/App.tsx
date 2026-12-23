import React, { useEffect, useState } from 'react';
import {
  BarChart3, BedDouble, BookOpen, Bot, CheckCircle2, ClipboardList,
  LogOut, MessageSquare, Plus, RefreshCw, Send, Settings, ShieldAlert,
  Ticket, Trash2, Upload, Users, UserCheck, XCircle,
} from 'lucide-react';
import { api, getToken, setToken } from './services/api';
import AuthPage from './pages/AuthPage';

type Tab = 'overview' | 'conversations' | 'bookings' | 'tickets' | 'knowledge' | 'settings' | 'team' | 'audit';

export default function App() {
  const [user, setUser] = useState<{ email: string; fullName: string } | null>(() => {
    const raw = localStorage.getItem('opsagent_user');
    return getToken() && raw ? JSON.parse(raw) : null;
  });
  const [businesses, setBusinesses] = useState<any[]>([]);
  const [bizId, setBizId] = useState<string>('');
  const [tab, setTab] = useState<Tab>('overview');
  const [notice, setNotice] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);
  const [creatingBiz, setCreatingBiz] = useState(false);
  const [bizForm, setBizForm] = useState({ name: '', email: '', phone: '', address: '', timezone: 'Asia/Kolkata' });

  const flash = (kind: 'error' | 'success', text: string) => {
    setNotice({ kind, text });
    setTimeout(() => setNotice(null), 4500);
  };

  const loadBusinesses = async () => {
    const list = await api.listBusinesses();
    setBusinesses(list);
    if (list.length > 0 && !list.some((b: any) => b.id === bizId)) {
      setBizId(list[0].id);
    }
  };

  useEffect(() => {
    if (user) loadBusinesses().catch((e) => flash('error', e.message));
  }, [user]);

  const logout = () => {
    setToken(null);
    localStorage.removeItem('opsagent_user');
    setUser(null);
    setBusinesses([]);
    setBizId('');
  };

  const handleCreateBiz = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const created = await api.createBusiness(bizForm);
      setBizForm({ name: '', email: '', phone: '', address: '', timezone: 'Asia/Kolkata' });
      setCreatingBiz(false);
      await loadBusinesses();
      setBizId(created.id);
      flash('success', `Created business "${created.name}"`);
    } catch (err: any) {
      flash('error', err.message);
    }
  };

  if (!user) return <AuthPage onAuth={setUser} />;

  const activeBiz = businesses.find((b) => b.id === bizId);

  const navItems: { id: Tab; label: string; icon: React.ReactNode }[] = [
    { id: 'overview', label: 'Analytics', icon: <BarChart3 size={16} /> },
    { id: 'conversations', label: 'Conversations', icon: <MessageSquare size={16} /> },
    { id: 'bookings', label: 'Rooms & Bookings', icon: <BedDouble size={16} /> },
    { id: 'tickets', label: 'Support Tickets', icon: <Ticket size={16} /> },
    { id: 'knowledge', label: 'Knowledge Base', icon: <BookOpen size={16} /> },
    { id: 'settings', label: 'Chatbot & Widget', icon: <Settings size={16} /> },
    { id: 'team', label: 'Team & Roles', icon: <Users size={16} /> },
    { id: 'audit', label: 'Audit Logs', icon: <ClipboardList size={16} /> },
  ];

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-dot">O</div>
          <div>
            <div>OpsAgent</div>
            <div style={{ fontSize: 11, color: '#94a3b8', fontWeight: 400 }}>Customer Operations AI</div>
          </div>
        </div>

        {navItems.map((item) => (
          <button
            key={item.id}
            className={`nav-btn ${tab === item.id ? 'active' : ''}`}
            onClick={() => setTab(item.id)}
          >
            {item.icon} {item.label}
          </button>
        ))}

        <div className="sidebar-footer">
          <div style={{ fontSize: 12, padding: '0 8px' }}>
            <div style={{ color: '#fff', fontWeight: 600 }}>{user.fullName}</div>
            <div style={{ color: '#94a3b8', fontSize: 11 }}>{user.email}</div>
          </div>
          <button className="nav-btn" onClick={logout}>
            <LogOut size={15} /> Sign Out
          </button>
        </div>
      </aside>

      <main className="main">
        <header className="topbar">
          <div className="row">
            <h1>{activeBiz ? activeBiz.name : 'Welcome to OpsAgent'}</h1>
            {businesses.length > 0 && (
              <select
                value={bizId}
                onChange={(e) => setBizId(e.target.value)}
                style={{ padding: '6px 10px', borderRadius: 8, border: '1px solid var(--border)' }}
              >
                {businesses.map((b) => (
                  <option key={b.id} value={b.id}>{b.name}</option>
                ))}
              </select>
            )}
          </div>
          <button className="btn btn-secondary btn-sm" onClick={() => setCreatingBiz(!creatingBiz)}>
            <Plus size={14} /> New Business
          </button>
        </header>

        <div className="content">
          {notice && (
            <div className={`alert ${notice.kind === 'error' ? 'alert-error' : 'alert-success'}`}>
              {notice.text}
            </div>
          )}

          {(creatingBiz || businesses.length === 0) && (
            <div className="card" style={{ marginBottom: 20 }}>
              <h2>Register a Hotel / Business</h2>
              <form onSubmit={handleCreateBiz} className="grid grid-2">
                <div className="field"><label>Business Name</label><input value={bizForm.name} onChange={(e) => setBizForm({ ...bizForm, name: e.target.value })} required /></div>
                <div className="field"><label>Business Email</label><input type="email" value={bizForm.email} onChange={(e) => setBizForm({ ...bizForm, email: e.target.value })} required /></div>
                <div className="field"><label>Phone</label><input value={bizForm.phone} onChange={(e) => setBizForm({ ...bizForm, phone: e.target.value })} /></div>
                <div className="field"><label>Timezone</label><input value={bizForm.timezone} onChange={(e) => setBizForm({ ...bizForm, timezone: e.target.value })} /></div>
                <div className="field" style={{ gridColumn: '1 / -1' }}><label>Address</label><input value={bizForm.address} onChange={(e) => setBizForm({ ...bizForm, address: e.target.value })} /></div>
                <div className="row">
                  <button className="btn btn-primary" type="submit">Create Business</button>
                  {businesses.length > 0 && <button className="btn btn-secondary" type="button" onClick={() => setCreatingBiz(false)}>Cancel</button>}
                </div>
              </form>
            </div>
          )}

          {bizId && tab === 'overview' && <OverviewTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'conversations' && <ConversationsTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'bookings' && <BookingsTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'tickets' && <TicketsTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'knowledge' && <KnowledgeTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'settings' && <SettingsTab bizId={bizId} business={activeBiz} onUpdated={loadBusinesses} flash={flash} />}
          {bizId && tab === 'team' && <TeamTab bizId={bizId} flash={flash} />}
          {bizId && tab === 'audit' && <AuditTab bizId={bizId} flash={flash} />}
        </div>
      </main>
    </div>
  );
}

/* ==================== OVERVIEW & ANALYTICS ==================== */
function OverviewTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [data, setData] = useState<any>(null);

  const load = () => api.getAnalytics(bizId).then(setData).catch((e) => flash('error', e.message));
  useEffect(() => { load(); }, [bizId]);

  if (!data) return <div className="card">Loading analytics...</div>;

  const intents = Object.entries(data.intentBreakdown || {}) as [string, number][];
  const maxIntent = Math.max(1, ...intents.map(([, v]) => v));

  return (
    <div className="grid" style={{ gap: 20 }}>
      <div className="grid grid-4">
        <StatCard label="Total Conversations" value={data.totalConversations} sub={`${data.openConversations} open • ${data.resolvedConversations} resolved`} />
        <StatCard label="Escalated / Takeover" value={data.escalatedConversations} sub={`${data.pendingApprovals} pending approvals`} />
        <StatCard label="Confirmed Bookings" value={data.confirmedBookings} sub={`${data.cancelledBookings} cancelled • ${data.totalBookings} total`} />
        <StatCard label="Open Support Tickets" value={data.openTickets} sub={`${data.totalTickets} total • ${data.totalDocuments} docs`} />
        <StatCard label="Agent Executions" value={data.totalAgentExecutions} sub={`${data.failedAgentExecutions} failed`} />
        <StatCard label="Tool Failure Rate" value={`${data.toolFailureRatePct}%`} sub={`Avg latency: ${data.avgLatencyMs} ms`} />
        <StatCard label="AI Tokens Used" value={data.totalTokensUsed.toLocaleString()} sub="Prompt + completion" />
        <StatCard label="Estimated AI Cost" value={`$${Number(data.totalEstimatedCostUsd).toFixed(4)}`} sub="Cumulative USD" />
      </div>

      <div className="grid grid-2">
        <div className="card">
          <div className="row-between"><h3>Intent Routing Breakdown</h3><button className="btn btn-secondary btn-sm" onClick={load}><RefreshCw size={13} /></button></div>
          {intents.length === 0 ? <p style={{ color: 'var(--muted)' }}>No agent executions yet.</p> : intents.map(([k, v]) => (
            <div className="bar-row" key={k}>
              <span style={{ width: 110, fontWeight: 600, fontSize: 12 }}>{k}</span>
              <div className="bar-track"><div className="bar-fill" style={{ width: `${(v / maxIntent) * 100}%` }} /></div>
              <span style={{ width: 32, textAlign: 'right', fontWeight: 700 }}>{v}</span>
            </div>
          ))}
        </div>

        <div className="card">
          <h3>LLM Provider Usage</h3>
          {Object.keys(data.providerBreakdown || {}).length === 0 ? (
            <p style={{ color: 'var(--muted)' }}>No provider calls recorded yet.</p>
          ) : (
            Object.entries(data.providerBreakdown).map(([p, count]: any) => (
              <div className="row-between" key={p} style={{ padding: '8px 0', borderBottom: '1px solid var(--border)' }}>
                <span className="badge badge-indigo">{p}</span>
                <strong>{count} runs</strong>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
}

function StatCard({ label, value, sub }: { label: string; value: any; sub: string }) {
  return (
    <div className="card">
      <div className="stat-label">{label}</div>
      <div className="stat-value">{value}</div>
      <div className="stat-sub">{sub}</div>
    </div>
  );
}

/* ==================== CONVERSATIONS & HITL ==================== */
function ConversationsTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [convs, setConvs] = useState<any[]>([]);
  const [selectedId, setSelectedId] = useState<string>('');
  const [detail, setDetail] = useState<any>(null);
  const [executions, setExecutions] = useState<any[]>([]);
  const [approvals, setApprovals] = useState<any[]>([]);
  const [draft, setDraft] = useState('');
  const [simCustomerMsg, setSimCustomerMsg] = useState('');
  const [busy, setBusy] = useState(false);

  const loadList = async () => {
    const [c, a] = await Promise.all([api.listConversations(bizId), api.listApprovals(bizId, 'PENDING')]);
    setConvs(c);
    setApprovals(a);
    if (c.length > 0 && !selectedId) setSelectedId(c[0].id);
  };

  const loadDetail = async (id: string) => {
    if (!id) return;
    const [d, ex] = await Promise.all([api.getConversation(id, bizId), api.listExecutions(id, bizId)]);
    setDetail(d);
    setExecutions(ex);
  };

  useEffect(() => { setSelectedId(''); setDetail(null); loadList().catch((e) => flash('error', e.message)); }, [bizId]);
  useEffect(() => { if (selectedId) loadDetail(selectedId).catch((e) => flash('error', e.message)); }, [selectedId]);

  const sendStaffReply = async () => {
    if (!draft.trim() || !selectedId) return;
    setBusy(true);
    try {
      await api.addMessage(selectedId, { businessId: bizId, senderType: 'STAFF', content: draft });
      setDraft('');
      await loadDetail(selectedId);
    } catch (e: any) { flash('error', e.message); } finally { setBusy(false); }
  };

  const sendAiTest = async () => {
    if (!simCustomerMsg.trim() || !selectedId) return;
    setBusy(true);
    try {
      await api.aiReply(selectedId, { businessId: bizId, message: simCustomerMsg });
      setSimCustomerMsg('');
      await Promise.all([loadList(), loadDetail(selectedId)]);
    } catch (e: any) { flash('error', e.message); } finally { setBusy(false); }
  };

  const takeover = async (status: string) => {
    if (!selectedId) return;
    try {
      await api.updateConversationStatus(selectedId, { businessId: bizId, status });
      await Promise.all([loadList(), loadDetail(selectedId)]);
      flash('success', `Conversation status set to ${status}`);
    } catch (e: any) { flash('error', e.message); }
  };

  const decide = async (approvalId: string, approved: boolean) => {
    setBusy(true);
    try {
      await api.decideApproval(approvalId, { businessId: bizId, approved, note: approved ? 'Approved via dashboard' : 'Rejected via dashboard' });
      await Promise.all([loadList(), loadDetail(selectedId)]);
      flash('success', approved ? 'Action approved and executed' : 'Action rejected');
    } catch (e: any) { flash('error', e.message); } finally { setBusy(false); }
  };

  const convApprovals = approvals.filter((a) => a.conversationId === selectedId);
  const latestExec = executions[0];

  return (
    <div className="chat-layout">
      <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
        <div style={{ padding: '12px 14px', borderBottom: '1px solid var(--border)', fontWeight: 700 }} className="row-between">
          <span>Conversations ({convs.length})</span>
          <button className="btn btn-secondary btn-sm" onClick={loadList}><RefreshCw size={12} /></button>
        </div>
        {convs.length === 0 ? (
          <div style={{ padding: 18, color: 'var(--muted)' }}>No conversations yet. Start one from the widget or API.</div>
        ) : convs.map((c) => (
          <div
            key={c.id}
            className={`chat-list-item ${c.id === selectedId ? 'active' : ''}`}
            onClick={() => setSelectedId(c.id)}
          >
            <div className="row-between">
              <strong style={{ fontSize: 13 }}>{c.customerName || 'Guest'}</strong>
              <span className={`badge ${c.status === 'HUMAN_TAKEOVER' || c.status === 'ESCALATED' ? 'badge-amber' : c.status === 'CLOSED' ? 'badge-slate' : 'badge-green'}`}>
                {c.status}
              </span>
            </div>
            <div style={{ fontSize: 11, color: 'var(--muted)', marginTop: 4 }}>
              {c.channel} • {c.lastIntent || 'NEW'}
            </div>
          </div>
        ))}
      </div>

      <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        {!detail ? (
          <div style={{ color: 'var(--muted)' }}>Select a conversation to view messages.</div>
        ) : (
          <>
            <div className="row-between">
              <div>
                <strong>{detail.conversation.customerName || 'Customer'}</strong>
                <span className="badge badge-indigo" style={{ marginLeft: 8 }}>{detail.conversation.status}</span>
              </div>
              <div className="row">
                <button className="btn btn-secondary btn-sm" onClick={() => takeover('HUMAN_TAKEOVER')}><UserCheck size={13} /> Take Over</button>
                <button className="btn btn-secondary btn-sm" onClick={() => takeover('CLOSED')}>Close</button>
              </div>
            </div>

            {convApprovals.map((a) => (
              <div key={a.id} className="alert" style={{ background: 'var(--warning-soft)', border: '1px solid #fcd34d', marginBottom: 0 }}>
                <div className="row-between">
                  <div>
                    <strong><ShieldAlert size={14} style={{ verticalAlign: 'middle' }} /> Pending Approval: {a.actionType}</strong>
                    <div style={{ fontSize: 12, marginTop: 4 }}>{a.summary}</div>
                  </div>
                  <div className="row">
                    <button className="btn btn-success btn-sm" disabled={busy} onClick={() => decide(a.id, true)}><CheckCircle2 size={13} /> Approve</button>
                    <button className="btn btn-danger btn-sm" disabled={busy} onClick={() => decide(a.id, false)}><XCircle size={13} /> Reject</button>
                  </div>
                </div>
              </div>
            ))}

            <div className="messages-pane">
              {detail.messages.map((m: any) => (
                <div key={m.id} className={`msg msg-${m.senderType}`}>
                  <div>{m.content}</div>
                  <div className="msg-meta">{m.senderType} • {new Date(m.createdAt).toLocaleTimeString()}</div>
                </div>
              ))}
            </div>

            <div className="row">
              <input
                style={{ flex: 1, padding: 9, borderRadius: 8, border: '1px solid var(--border)' }}
                placeholder="Reply as human staff..."
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && sendStaffReply()}
              />
              <button className="btn btn-primary" disabled={busy} onClick={sendStaffReply}><Send size={14} /> Staff Reply</button>
            </div>

            <div className="row" style={{ borderTop: '1px solid var(--border)', paddingTop: 10 }}>
              <input
                style={{ flex: 1, padding: 9, borderRadius: 8, border: '1px solid var(--border)' }}
                placeholder="Simulate customer message -> AI agent..."
                value={simCustomerMsg}
                onChange={(e) => setSimCustomerMsg(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && sendAiTest()}
              />
              <button className="btn btn-secondary" disabled={busy} onClick={sendAiTest}><Bot size={14} /> Test AI</button>
            </div>
          </>
        )}
      </div>

      <div className="card">
        <h3>Agent Execution Telemetry</h3>
        {!latestExec ? (
          <p style={{ color: 'var(--muted)', fontSize: 12 }}>No AI execution recorded for this conversation yet.</p>
        ) : (
          <div style={{ fontSize: 12, display: 'flex', flexDirection: 'column', gap: 8 }}>
            <div><strong>Execution ID:</strong><br /><code>{latestExec.executionId}</code></div>
            <div className="row-between"><span>Intent</span><span className="badge badge-indigo">{latestExec.intent}</span></div>
            <div className="row-between"><span>Status</span><span className={`badge ${latestExec.status === 'FAILED' ? 'badge-red' : 'badge-green'}`}>{latestExec.status}</span></div>
            <div className="row-between"><span>Provider</span><span>{latestExec.provider} / {latestExec.model}</span></div>
            <div className="row-between"><span>Latency</span><span>{latestExec.latencyMs} ms</span></div>
            <div className="row-between"><span>Tokens</span><span>{latestExec.totalTokens}</span></div>
            <div className="row-between"><span>Cost</span><span>${Number(latestExec.estimatedCostUsd).toFixed(6)}</span></div>
            <div>
              <strong>Tool Calls</strong>
              <div className="code-box" style={{ marginTop: 4, maxHeight: 160 }}>{latestExec.toolCallsJson}</div>
            </div>
            <div>
              <strong>RAG Citations</strong>
              <div className="code-box" style={{ marginTop: 4, maxHeight: 160 }}>{latestExec.citationsJson}</div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

/* ==================== ROOMS, CUSTOMERS & BOOKINGS ==================== */
function BookingsTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [rooms, setRooms] = useState<any[]>([]);
  const [bookings, setBookings] = useState<any[]>([]);
  const [customers, setCustomers] = useState<any[]>([]);
  const [roomForm, setRoomForm] = useState({ name: '', description: '', pricePerNight: '4500', maxGuests: '2', totalRooms: '5' });
  const [custForm, setCustForm] = useState({ fullName: '', email: '', phone: '' });
  const [bookForm, setBookForm] = useState({ roomId: '', customerId: '', checkInDate: '', checkOutDate: '', guestCount: '2', roomsBooked: '1' });

  const load = async () => {
    const [r, b, c] = await Promise.all([api.listRooms(bizId), api.listBookings(bizId), api.listCustomers(bizId)]);
    setRooms(r); setBookings(b); setCustomers(c);
    if (r[0] && !bookForm.roomId) setBookForm((f) => ({ ...f, roomId: r[0].id }));
    if (c[0] && !bookForm.customerId) setBookForm((f) => ({ ...f, customerId: c[0].id }));
  };
  useEffect(() => { load().catch((e) => flash('error', e.message)); }, [bizId]);

  const addRoom = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.createRoom(bizId, { ...roomForm, pricePerNight: Number(roomForm.pricePerNight), maxGuests: Number(roomForm.maxGuests), totalRooms: Number(roomForm.totalRooms) });
      setRoomForm({ name: '', description: '', pricePerNight: '4500', maxGuests: '2', totalRooms: '5' });
      await load(); flash('success', 'Room type created');
    } catch (err: any) { flash('error', err.message); }
  };

  const addCustomer = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.createCustomer({ businessId: bizId, ...custForm });
      setCustForm({ fullName: '', email: '', phone: '' });
      await load(); flash('success', 'Customer added');
    } catch (err: any) { flash('error', err.message); }
  };

  const addBooking = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.createBooking({
        businessId: bizId,
        roomId: bookForm.roomId,
        customerId: bookForm.customerId,
        checkInDate: bookForm.checkInDate,
        checkOutDate: bookForm.checkOutDate,
        guestCount: Number(bookForm.guestCount),
        roomsBooked: Number(bookForm.roomsBooked),
        idempotencyKey: `ui_${Date.now()}`,
      });
      await load(); flash('success', 'Booking confirmed');
    } catch (err: any) { flash('error', err.message); }
  };

  const cancel = async (b: any) => {
    try {
      await api.cancelBooking(b.id, { businessId: bizId, customerId: b.customerId, reason: 'Cancelled from dashboard' });
      await load(); flash('success', 'Booking cancelled');
    } catch (err: any) { flash('error', err.message); }
  };

  return (
    <div className="grid" style={{ gap: 20 }}>
      <div className="grid grid-2">
        <div className="card">
          <h3>Add Room Type</h3>
          <form onSubmit={addRoom}>
            <div className="field"><label>Name</label><input value={roomForm.name} onChange={(e) => setRoomForm({ ...roomForm, name: e.target.value })} required placeholder="Deluxe King" /></div>
            <div className="row">
              <div className="field" style={{ flex: 1 }}><label>Price / Night</label><input type="number" value={roomForm.pricePerNight} onChange={(e) => setRoomForm({ ...roomForm, pricePerNight: e.target.value })} required /></div>
              <div className="field" style={{ flex: 1 }}><label>Max Guests</label><input type="number" value={roomForm.maxGuests} onChange={(e) => setRoomForm({ ...roomForm, maxGuests: e.target.value })} required /></div>
              <div className="field" style={{ flex: 1 }}><label>Total Rooms</label><input type="number" value={roomForm.totalRooms} onChange={(e) => setRoomForm({ ...roomForm, totalRooms: e.target.value })} required /></div>
            </div>
            <button className="btn btn-primary btn-sm" type="submit">Add Room</button>
          </form>
        </div>

        <div className="card">
          <h3>Add Customer</h3>
          <form onSubmit={addCustomer}>
            <div className="field"><label>Full Name</label><input value={custForm.fullName} onChange={(e) => setCustForm({ ...custForm, fullName: e.target.value })} required /></div>
            <div className="row">
              <div className="field" style={{ flex: 1 }}><label>Email</label><input type="email" value={custForm.email} onChange={(e) => setCustForm({ ...custForm, email: e.target.value })} /></div>
              <div className="field" style={{ flex: 1 }}><label>Phone</label><input value={custForm.phone} onChange={(e) => setCustForm({ ...custForm, phone: e.target.value })} /></div>
            </div>
            <button className="btn btn-primary btn-sm" type="submit">Save Customer</button>
          </form>
        </div>
      </div>

      <div className="card">
        <h3>Room Inventory ({rooms.length})</h3>
        <table>
          <thead><tr><th>Room</th><th>Price/Night</th><th>Capacity</th><th>Total Rooms</th><th></th></tr></thead>
          <tbody>
            {rooms.map((r) => (
              <tr key={r.id}>
                <td><strong>{r.name}</strong><div style={{ fontSize: 12, color: 'var(--muted)' }}>{r.description}</div></td>
                <td>{r.pricePerNight}</td><td>{r.maxGuests} guests</td><td>{r.totalRooms}</td>
                <td><button className="btn btn-secondary btn-sm" onClick={() => api.deleteRoom(bizId, r.id).then(load)}><Trash2 size={12} /></button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="card">
        <h3>Create Booking</h3>
        <form onSubmit={addBooking} className="row">
          <select value={bookForm.roomId} onChange={(e) => setBookForm({ ...bookForm, roomId: e.target.value })} required style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)' }}>
            <option value="">Select room</option>{rooms.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
          </select>
          <select value={bookForm.customerId} onChange={(e) => setBookForm({ ...bookForm, customerId: e.target.value })} required style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)' }}>
            <option value="">Select customer</option>{customers.map((c) => <option key={c.id} value={c.id}>{c.fullName}</option>)}
          </select>
          <input type="date" value={bookForm.checkInDate} onChange={(e) => setBookForm({ ...bookForm, checkInDate: e.target.value })} required style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)' }} />
          <input type="date" value={bookForm.checkOutDate} onChange={(e) => setBookForm({ ...bookForm, checkOutDate: e.target.value })} required style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)' }} />
          <input type="number" min={1} value={bookForm.guestCount} onChange={(e) => setBookForm({ ...bookForm, guestCount: e.target.value })} style={{ width: 70, padding: 8, borderRadius: 8, border: '1px solid var(--border)' }} />
          <button className="btn btn-primary btn-sm" type="submit">Book Room</button>
        </form>
      </div>

      <div className="card">
        <h3>Bookings ({bookings.length})</h3>
        <table>
          <thead><tr><th>Room</th><th>Customer</th><th>Dates</th><th>Total</th><th>Status</th><th></th></tr></thead>
          <tbody>
            {bookings.map((b) => (
              <tr key={b.id}>
                <td><strong>{b.roomName}</strong></td>
                <td>{b.customerName}</td>
                <td>{b.checkInDate} → {b.checkOutDate}</td>
                <td>{b.totalPrice}</td>
                <td><span className={`badge ${b.status === 'CONFIRMED' ? 'badge-green' : 'badge-red'}`}>{b.status}</span></td>
                <td>{b.status === 'CONFIRMED' && <button className="btn btn-secondary btn-sm" onClick={() => cancel(b)}>Cancel</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/* ==================== SUPPORT TICKETS ==================== */
function TicketsTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [tickets, setTickets] = useState<any[]>([]);
  const load = () => api.listTickets(bizId).then(setTickets).catch((e) => flash('error', e.message));
  useEffect(() => { load(); }, [bizId]);

  const setStatus = async (id: string, status: string) => {
    await api.updateTicket(id, { businessId: bizId, status });
    load();
  };

  return (
    <div className="card">
      <div className="row-between"><h3>Support Tickets ({tickets.length})</h3><button className="btn btn-secondary btn-sm" onClick={load}><RefreshCw size={12} /></button></div>
      <table>
        <thead><tr><th>Subject</th><th>Priority</th><th>Status</th><th>Created</th><th>Action</th></tr></thead>
        <tbody>
          {tickets.map((t) => (
            <tr key={t.id}>
              <td><strong>{t.subject}</strong><div style={{ fontSize: 12, color: 'var(--muted)' }}>{t.description}</div></td>
              <td><span className={`badge ${t.priority === 'HIGH' || t.priority === 'URGENT' ? 'badge-red' : 'badge-amber'}`}>{t.priority}</span></td>
              <td><span className="badge badge-indigo">{t.status}</span></td>
              <td>{new Date(t.createdAt).toLocaleDateString()}</td>
              <td>
                <select value={t.status} onChange={(e) => setStatus(t.id, e.target.value)} style={{ padding: 5, borderRadius: 6, border: '1px solid var(--border)' }}>
                  <option value="OPEN">OPEN</option>
                  <option value="IN_PROGRESS">IN_PROGRESS</option>
                  <option value="RESOLVED">RESOLVED</option>
                  <option value="CLOSED">CLOSED</option>
                </select>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/* ==================== KNOWLEDGE BASE (RAG) ==================== */
function KnowledgeTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [docs, setDocs] = useState<any[]>([]);
  const [file, setFile] = useState<File | null>(null);
  const [strategy, setStrategy] = useState('recursive');
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<any[]>([]);

  const load = () => api.listDocuments(bizId).then(setDocs).catch((e) => flash('error', e.message));
  useEffect(() => { load(); }, [bizId]);

  const upload = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!file) return;
    try {
      await api.uploadDocument(bizId, file, strategy);
      setFile(null);
      await load();
      flash('success', 'Document uploaded and queued for background ingestion');
    } catch (err: any) { flash('error', err.message); }
  };

  const runSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const r = await api.searchKnowledge(bizId, query, 5);
      setResults(r.results || []);
    } catch (err: any) { flash('error', err.message); }
  };

  return (
    <div className="grid" style={{ gap: 20 }}>
      <div className="grid grid-2">
        <div className="card">
          <h3>Upload Knowledge Document (PDF, DOCX, TXT)</h3>
          <form onSubmit={upload}>
            <div className="field"><label>Document File (max 10 MB)</label><input type="file" accept=".pdf,.docx,.txt" onChange={(e) => setFile(e.target.files?.[0] || null)} required /></div>
            <div className="field">
              <label>Chunking Strategy</label>
              <select value={strategy} onChange={(e) => setStrategy(e.target.value)}>
                <option value="recursive">Recursive (balanced default)</option>
                <option value="heading">Heading-Aware (policies & manuals)</option>
                <option value="overlapping">Overlapping Sliding Window</option>
                <option value="fixed">Fixed-Size</option>
              </select>
            </div>
            <button className="btn btn-primary btn-sm" type="submit"><Upload size={13} /> Upload & Ingest</button>
          </form>
        </div>

        <div className="card">
          <h3>Test Hybrid RAG Retrieval</h3>
          <form onSubmit={runSearch} className="row" style={{ marginBottom: 12 }}>
            <input style={{ flex: 1, padding: 8, borderRadius: 8, border: '1px solid var(--border)' }} value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Ask a policy question..." required />
            <button className="btn btn-secondary btn-sm" type="submit">Search</button>
          </form>
          {results.map((r, i) => (
            <div key={i} style={{ padding: 10, borderRadius: 8, background: '#f8fafc', border: '1px solid var(--border)', marginBottom: 8, fontSize: 12 }}>
              <div className="row-between"><strong>{r.file_name} #{r.chunk_index}</strong><span className="badge badge-indigo">score {r.combined_score}</span></div>
              <div style={{ marginTop: 4 }}>{r.content}</div>
            </div>
          ))}
        </div>
      </div>

      <div className="card">
        <div className="row-between"><h3>Uploaded Documents ({docs.length})</h3><button className="btn btn-secondary btn-sm" onClick={load}><RefreshCw size={12} /></button></div>
        <table>
          <thead><tr><th>File</th><th>Strategy</th><th>Chunks</th><th>Status</th><th>Size</th><th>Actions</th></tr></thead>
          <tbody>
            {docs.map((d) => (
              <tr key={d.id}>
                <td><strong>{d.fileName}</strong>{d.errorMessage && <div style={{ color: 'var(--danger)', fontSize: 11 }}>{d.errorMessage}</div>}</td>
                <td>{d.chunkingStrategy}</td>
                <td>{d.chunkCount}</td>
                <td><span className={`badge ${d.status === 'COMPLETED' ? 'badge-green' : d.status === 'FAILED' ? 'badge-red' : 'badge-amber'}`}>{d.status}</span></td>
                <td>{(d.fileSizeBytes / 1024).toFixed(1)} KB</td>
                <td className="row">
                  <button className="btn btn-secondary btn-sm" onClick={() => api.reingestDocument(bizId, d.id).then(load)}>Re-ingest</button>
                  <button className="btn btn-secondary btn-sm" onClick={() => api.deleteDocument(bizId, d.id).then(load)}><Trash2 size={12} /></button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/* ==================== SETTINGS & EMBEDDABLE WIDGET ==================== */
function SettingsTab({ bizId, business, onUpdated, flash }: { bizId: string; business: any; onUpdated: any; flash: any }) {
  const [settings, setSettings] = useState<any>(null);
  const [profile, setProfile] = useState({ name: '', phone: '', address: '', timezone: 'UTC' });

  useEffect(() => {
    if (business) setProfile({ name: business.name || '', phone: business.phone || '', address: business.address || '', timezone: business.timezone || 'UTC' });
    api.getSettings(bizId).then(setSettings).catch((e) => flash('error', e.message));
  }, [bizId, business]);

  if (!settings) return <div className="card">Loading settings...</div>;

  const saveSettings = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const updated = await api.updateSettings(bizId, {
        welcomeMessage: settings.welcomeMessage,
        currency: settings.currency,
        aiEnabled: settings.aiEnabled,
        botName: settings.botName,
        botInstructions: settings.botInstructions,
        llmProvider: settings.llmProvider,
        llmModel: settings.llmModel,
        temperature: Number(settings.temperature),
        escalationEmail: settings.escalationEmail || null,
        requireBookingApproval: settings.requireBookingApproval,
      });
      setSettings(updated);
      flash('success', 'Chatbot settings saved');
    } catch (err: any) { flash('error', err.message); }
  };

  const saveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.updateBusiness(bizId, profile);
      await onUpdated();
      flash('success', 'Business profile updated');
    } catch (err: any) { flash('error', err.message); }
  };

  const apiBase = (import.meta.env.VITE_API_BASE as string) || 'http://localhost:8080';
  const widgetSnippet = `<script\n  src="${window.location.origin}/widget.js"\n  data-business-id="${settings.publicId}"\n  data-api-base="${apiBase}">\n</script>`;

  return (
    <div className="grid" style={{ gap: 20 }}>
      <div className="grid grid-2">
        <div className="card">
          <h3>Business Profile</h3>
          <form onSubmit={saveProfile}>
            <div className="field"><label>Name</label><input value={profile.name} onChange={(e) => setProfile({ ...profile, name: e.target.value })} required /></div>
            <div className="field"><label>Phone</label><input value={profile.phone} onChange={(e) => setProfile({ ...profile, phone: e.target.value })} /></div>
            <div className="field"><label>Timezone</label><input value={profile.timezone} onChange={(e) => setProfile({ ...profile, timezone: e.target.value })} /></div>
            <div className="field"><label>Address</label><textarea rows={2} value={profile.address} onChange={(e) => setProfile({ ...profile, address: e.target.value })} /></div>
            <button className="btn btn-primary btn-sm" type="submit">Save Profile</button>
          </form>
        </div>

        <div className="card">
          <h3>Chatbot & LLM Configuration</h3>
          <form onSubmit={saveSettings}>
            <div className="row">
              <div className="field" style={{ flex: 1 }}><label>Bot Name</label><input value={settings.botName} onChange={(e) => setSettings({ ...settings, botName: e.target.value })} required /></div>
              <div className="field" style={{ width: 90 }}><label>Currency</label><input value={settings.currency} onChange={(e) => setSettings({ ...settings, currency: e.target.value })} required /></div>
            </div>
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>LLM Provider</label>
                <select value={settings.llmProvider} onChange={(e) => setSettings({ ...settings, llmProvider: e.target.value, llmModel: e.target.value === 'openai' ? 'gpt-4o-mini' : 'gemini-3.5-flash-lite' })}>
                  <option value="gemini">Gemini</option>
                  <option value="openai">OpenAI</option>
                </select>
              </div>
              <div className="field" style={{ flex: 1 }}><label>Model</label><input value={settings.llmModel} onChange={(e) => setSettings({ ...settings, llmModel: e.target.value })} required /></div>
              <div className="field" style={{ width: 90 }}><label>Temp</label><input type="number" step="0.1" min="0" max="1.5" value={settings.temperature} onChange={(e) => setSettings({ ...settings, temperature: e.target.value })} /></div>
            </div>
            <div className="field"><label>Welcome Message</label><input value={settings.welcomeMessage || ''} onChange={(e) => setSettings({ ...settings, welcomeMessage: e.target.value })} /></div>
            <div className="field"><label>Custom Instructions</label><textarea rows={2} value={settings.botInstructions || ''} onChange={(e) => setSettings({ ...settings, botInstructions: e.target.value })} placeholder="Always remain polite and mention breakfast is complimentary." /></div>
            <div className="row" style={{ marginBottom: 12 }}>
              <label className="row" style={{ fontSize: 13 }}><input type="checkbox" checked={settings.aiEnabled} onChange={(e) => setSettings({ ...settings, aiEnabled: e.target.checked })} /> AI Enabled</label>
              <label className="row" style={{ fontSize: 13 }}><input type="checkbox" checked={settings.requireBookingApproval} onChange={(e) => setSettings({ ...settings, requireBookingApproval: e.target.checked })} /> Require HITL Booking Approval</label>
            </div>
            <button className="btn btn-primary btn-sm" type="submit">Save Chatbot Settings</button>
          </form>
        </div>
      </div>

      <div className="card">
        <h3>Embeddable Website Widget</h3>
        <p style={{ fontSize: 13, color: 'var(--muted)', marginTop: 0 }}>
          Paste this snippet before <code>&lt;/body&gt;</code> on any customer-facing hotel website. The <code>public_id</code> is only a routing identifier, never an auth secret.
        </p>
        <div className="code-box">{widgetSnippet}</div>
        <button className="btn btn-secondary btn-sm" style={{ marginTop: 10 }} onClick={() => { navigator.clipboard.writeText(widgetSnippet); flash('success', 'Widget snippet copied'); }}>
          Copy Snippet
        </button>
      </div>
    </div>
  );
}

/* ==================== TEAM & ROLES ==================== */
function TeamTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [members, setMembers] = useState<any[]>([]);
  const [form, setForm] = useState({ email: '', role: 'STAFF' });
  const load = () => api.listMembers(bizId).then(setMembers).catch((e) => flash('error', e.message));
  useEffect(() => { load(); }, [bizId]);

  const invite = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.addMember(bizId, form);
      setForm({ email: '', role: 'STAFF' });
      await load(); flash('success', 'Team member added');
    } catch (err: any) { flash('error', err.message); }
  };

  return (
    <div className="card">
      <h3>Team & Role Management</h3>
      <form onSubmit={invite} className="row" style={{ marginBottom: 16 }}>
        <input type="email" placeholder="staff@hotel.com" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} required style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)', minWidth: 240 }} />
        <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })} style={{ padding: 8, borderRadius: 8, border: '1px solid var(--border)' }}>
          <option value="ADMIN">ADMIN</option><option value="STAFF">STAFF</option>
        </select>
        <button className="btn btn-primary btn-sm" type="submit">Add Member</button>
      </form>
      <table>
        <thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Action</th></tr></thead>
        <tbody>
          {members.map((m) => (
            <tr key={m.id}>
              <td><strong>{m.fullName}</strong></td><td>{m.email}</td>
              <td><span className="badge badge-indigo">{m.role}</span></td>
              <td>{m.role !== 'OWNER' && <button className="btn btn-secondary btn-sm" onClick={() => api.removeMember(bizId, m.id).then(load)}>Remove</button>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/* ==================== AUDIT LOGS ==================== */
function AuditTab({ bizId, flash }: { bizId: string; flash: any }) {
  const [logs, setLogs] = useState<any[]>([]);
  const [actionFilter, setActionFilter] = useState('');
  const load = () => api.listAuditLogs(bizId, actionFilter || undefined).then(setLogs).catch((e) => flash('error', e.message));
  useEffect(() => { load(); }, [bizId]);

  return (
    <div className="card">
      <div className="row-between" style={{ marginBottom: 12 }}>
        <h3>Immutable Audit Logs ({logs.length})</h3>
        <div className="row">
          <input placeholder="Filter by action (e.g. CREATE_BOOKING)" value={actionFilter} onChange={(e) => setActionFilter(e.target.value)} style={{ padding: 7, borderRadius: 8, border: '1px solid var(--border)' }} />
          <button className="btn btn-secondary btn-sm" onClick={load}>Filter</button>
        </div>
      </div>
      <table>
        <thead><tr><th>Time</th><th>Actor</th><th>Action</th><th>Resource</th><th>Result</th><th>Details</th></tr></thead>
        <tbody>
          {logs.map((l) => (
            <tr key={l.id}>
              <td>{new Date(l.createdAt).toLocaleString()}</td>
              <td><span className="badge badge-slate">{l.actorType}</span></td>
              <td><strong>{l.action}</strong></td>
              <td>{l.resourceType}</td>
              <td><span className={`badge ${l.result === 'SUCCESS' ? 'badge-green' : 'badge-red'}`}>{l.result}</span></td>
              <td style={{ fontSize: 12, color: 'var(--muted)' }}>{l.details}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
