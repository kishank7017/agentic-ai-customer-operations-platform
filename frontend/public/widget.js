/**
 * Lightweight standalone embeddable website chat widget (Shadow-DOM isolated).
 * Usage:
 *   <script src="https://your-domain.com/widget.js" data-business-id="PUBLIC_BUSINESS_ID" data-api-base="https://api.your-domain.com"></script>
 *
 * SECURITY: data-business-id is ONLY a public routing identifier, never an authorization credential.
 */
(function () {
  if (window.__OPSAGENT_WIDGET_LOADED__) return;
  window.__OPSAGENT_WIDGET_LOADED__ = true;

  const script = document.currentScript || document.querySelector('script[data-business-id]');
  if (!script) return;

  const publicId = script.getAttribute('data-business-id');
  const apiBase = (script.getAttribute('data-api-base') || window.location.origin).replace(/\/$/, '');
  if (!publicId) {
    console.warn('[OpsAgent Widget] Missing data-business-id attribute');
    return;
  }

  const storageKey = `opsagent_session_${publicId}`;
  let session = null;
  try { session = JSON.parse(localStorage.getItem(storageKey) || 'null'); } catch (_) {}

  const host = document.createElement('div');
  host.id = 'opsagent-widget-root';
  document.body.appendChild(host);
  const shadow = host.attachShadow({ mode: 'open' });

  shadow.innerHTML = `
    <style>
      * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; }
      .bubble { position: fixed; bottom: 22px; right: 22px; width: 58px; height: 58px; border-radius: 50%; background: linear-gradient(135deg, #4f46e5, #7c3aed); color: #fff; border: 0; box-shadow: 0 10px 25px rgba(79,70,229,0.45); cursor: pointer; font-size: 24px; z-index: 999999; }
      .panel { position: fixed; bottom: 92px; right: 22px; width: 360px; max-width: calc(100vw - 32px); height: 500px; max-height: calc(100vh - 120px); background: #fff; border-radius: 16px; box-shadow: 0 20px 50px rgba(15,23,42,0.25); display: none; flex-direction: column; overflow: hidden; z-index: 999999; border: 1px solid #e2e8f0; }
      .panel.open { display: flex; }
      .hdr { background: #0f172a; color: #fff; padding: 14px 16px; display: flex; justify-content: space-between; align-items: center; }
      .hdr-title { font-weight: 700; font-size: 15px; }
      .hdr-sub { font-size: 11px; color: #94a3b8; }
      .close { background: none; border: 0; color: #cbd5e1; font-size: 20px; cursor: pointer; }
      .body { flex: 1; padding: 14px; overflow-y: auto; background: #f8fafc; display: flex; flex-direction: column; gap: 10px; }
      .msg { max-width: 85%; padding: 9px 12px; border-radius: 12px; font-size: 13px; line-height: 1.45; white-space: pre-wrap; }
      .msg-bot { align-self: flex-start; background: #fff; border: 1px solid #e2e8f0; color: #0f172a; }
      .msg-user { align-self: flex-end; background: #4f46e5; color: #fff; }
      .cit { font-size: 11px; color: #64748b; margin-top: 4px; }
      .approval { background: #fffbeb; border: 1px solid #fcd34d; border-radius: 10px; padding: 10px; font-size: 12px; }
      .approval-btns { display: flex; gap: 8px; margin-top: 8px; }
      .btn { padding: 7px 12px; border-radius: 8px; border: 0; cursor: pointer; font-weight: 600; font-size: 12px; }
      .btn-ok { background: #059669; color: #fff; }
      .btn-no { background: #dc2626; color: #fff; }
      .btn-primary { background: #4f46e5; color: #fff; }
      .foot { padding: 10px; border-top: 1px solid #e2e8f0; display: flex; gap: 8px; background: #fff; }
      input { flex: 1; padding: 8px 10px; border: 1px solid #cbd5e1; border-radius: 8px; font-size: 13px; outline: none; }
      .start-form { display: flex; flex-direction: column; gap: 10px; padding: 12px; }
    </style>
    <button class="bubble" id="toggle" aria-label="Open chat">💬</button>
    <div class="panel" id="panel">
      <div class="hdr">
        <div>
          <div class="hdr-title" id="botName">AI Concierge</div>
          <div class="hdr-sub" id="bizName">Customer Support</div>
        </div>
        <button class="close" id="close">×</button>
      </div>
      <div class="body" id="body"></div>
      <div class="foot" id="foot" style="display:none;">
        <input id="input" placeholder="Ask a question or book a room..." />
        <button class="btn btn-primary" id="send">Send</button>
      </div>
    </div>
  `;

  const $ = (id) => shadow.getElementById(id);
  let config = { botName: 'AI Concierge', businessName: 'Hotel Support', welcomeMessage: 'Welcome! How can I help you today?' };

  function addMessage(text, isUser, citations, pendingApproval) {
    const div = document.createElement('div');
    div.className = `msg ${isUser ? 'msg-user' : 'msg-bot'}`;
    div.textContent = text;
    if (citations && citations.length) {
      const cit = document.createElement('div');
      cit.className = 'cit';
      cit.textContent = 'Sources: ' + citations.map((c) => c.file_name || c.fileName).join(', ');
      div.appendChild(cit);
    }
    $('body').appendChild(div);

    if (pendingApproval && pendingApproval.id) {
      const card = document.createElement('div');
      card.className = 'approval';
      card.innerHTML = `<strong>Confirmation Required</strong><div>${pendingApproval.summary}</div>`;
      const btns = document.createElement('div');
      btns.className = 'approval-btns';
      const ok = document.createElement('button'); ok.className = 'btn btn-ok'; ok.textContent = 'Confirm';
      const no = document.createElement('button'); no.className = 'btn btn-no'; no.textContent = 'Decline';
      ok.onclick = () => decideApproval(pendingApproval.id, true, card);
      no.onclick = () => decideApproval(pendingApproval.id, false, card);
      btns.append(ok, no); card.appendChild(btns);
      $('body').appendChild(card);
    }
    $('body').scrollTop = $('body').scrollHeight;
  }

  async function decideApproval(approvalId, approved, cardEl) {
    cardEl.querySelectorAll('button').forEach((b) => (b.disabled = true));
    try {
      const res = await fetch(`${apiBase}/api/public/v1/widget/${publicId}/approvals/${approvalId}/decide`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ conversationId: session.conversationId, customerId: session.customerId, approved }),
      });
      const data = await res.json();
      addMessage(data.reply || 'Done.', false);
    } catch (_) {
      addMessage('Could not process confirmation right now.', false);
    }
  }

  function renderStartForm() {
    $('body').innerHTML = '';
    $('foot').style.display = 'none';
    const form = document.createElement('form');
    form.className = 'start-form';
    form.innerHTML = `
      <div class="msg msg-bot">${config.welcomeMessage}</div>
      <input name="fullName" placeholder="Your name" required />
      <input name="email" type="email" placeholder="Your email" required />
      <button class="btn btn-primary" type="submit">Start Chat</button>
    `;
    form.onsubmit = async (e) => {
      e.preventDefault();
      const fd = new FormData(form);
      const res = await fetch(`${apiBase}/api/public/v1/widget/${publicId}/sessions`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ fullName: fd.get('fullName'), email: fd.get('email') }),
      });
      if (!res.ok) { addMessage('Unable to start chat session.', false); return; }
      session = await res.json();
      localStorage.setItem(storageKey, JSON.stringify(session));
      renderChat();
    };
    $('body').appendChild(form);
  }

  async function renderChat() {
    $('body').innerHTML = '';
    $('foot').style.display = 'flex';
    addMessage(config.welcomeMessage, false);
    try {
      const res = await fetch(`${apiBase}/api/public/v1/widget/${publicId}/sessions/${session.conversationId}/messages?customerId=${session.customerId}`);
      if (res.ok) {
        const msgs = await res.json();
        msgs.forEach((m) => addMessage(m.content, m.senderType === 'CUSTOMER'));
      }
    } catch (_) {}
  }

  async function send() {
    const text = $('input').value.trim();
    if (!text || !session) return;
    $('input').value = '';
    addMessage(text, true);
    try {
      const res = await fetch(`${apiBase}/api/public/v1/widget/${publicId}/messages`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ conversationId: session.conversationId, customerId: session.customerId, message: text }),
      });
      const data = await res.json();
      addMessage(data.reply || 'I could not respond right now.', false, data.citations, data.pendingApproval);
    } catch (_) {
      addMessage('Connection error. Please try again shortly.', false);
    }
  }

  async function init() {
    try {
      const res = await fetch(`${apiBase}/api/public/v1/widget/${publicId}/config`);
      if (res.ok) {
        config = await res.json();
        $('botName').textContent = config.botName || 'AI Concierge';
        $('bizName').textContent = config.businessName || 'Hotel Support';
      }
    } catch (_) {}
    if (session && session.conversationId && session.customerId) renderChat();
    else renderStartForm();
  }

  $('toggle').onclick = () => { $('panel').classList.toggle('open'); if ($('panel').classList.contains('open')) init(); };
  $('close').onclick = () => $('panel').classList.remove('open');
  $('send').onclick = send;
  $('input').onkeydown = (e) => { if (e.key === 'Enter') send(); };
})();
