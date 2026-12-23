const API_BASE = (import.meta.env.VITE_API_BASE as string) || '';

export function getToken(): string | null {
  return localStorage.getItem('opsagent_token');
}

export function setToken(token: string | null) {
  if (token) localStorage.setItem('opsagent_token', token);
  else localStorage.removeItem('opsagent_token');
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getToken();
  const headers: Record<string, string> = {
    ...(options.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
    ...(options.headers as Record<string, string> | undefined),
  };
  if (token) headers['Authorization'] = `Bearer ${token}`;

  const res = await fetch(`${API_BASE}${path}`, { ...options, headers });
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    throw new Error(data?.message || data?.error || `HTTP ${res.status}`);
  }
  return data as T;
}

export const api = {
  register: (body: { email: string; password: string; fullName: string }) =>
    request<{ token: string; userId: string; email: string; fullName: string }>('/api/v1/auth/register', {
      method: 'POST', body: JSON.stringify(body),
    }),
  login: (body: { email: string; password: string }) =>
    request<{ token: string; userId: string; email: string; fullName: string }>('/api/v1/auth/login', {
      method: 'POST', body: JSON.stringify(body),
    }),

  listBusinesses: () => request<any[]>('/api/v1/businesses'),
  createBusiness: (body: any) => request<any>('/api/v1/businesses', { method: 'POST', body: JSON.stringify(body) }),
  updateBusiness: (id: string, body: any) => request<any>(`/api/v1/businesses/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  getSettings: (bizId: string) => request<any>(`/api/v1/businesses/${bizId}/settings`),
  updateSettings: (bizId: string, body: any) => request<any>(`/api/v1/businesses/${bizId}/settings`, { method: 'PUT', body: JSON.stringify(body) }),

  listMembers: (bizId: string) => request<any[]>(`/api/v1/businesses/${bizId}/members`),
  addMember: (bizId: string, body: { email: string; role: string }) => request<any>(`/api/v1/businesses/${bizId}/members`, { method: 'POST', body: JSON.stringify(body) }),
  updateMemberRole: (bizId: string, memberId: string, role: string) => request<any>(`/api/v1/businesses/${bizId}/members/${memberId}`, { method: 'PATCH', body: JSON.stringify({ role }) }),
  removeMember: (bizId: string, memberId: string) => request<void>(`/api/v1/businesses/${bizId}/members/${memberId}`, { method: 'DELETE' }),

  listRooms: (bizId: string) => request<any[]>(`/api/v1/businesses/${bizId}/rooms`),
  createRoom: (bizId: string, body: any) => request<any>(`/api/v1/businesses/${bizId}/rooms`, { method: 'POST', body: JSON.stringify(body) }),
  deleteRoom: (bizId: string, roomId: string) => request<void>(`/api/v1/businesses/${bizId}/rooms/${roomId}`, { method: 'DELETE' }),

  listCustomers: (bizId: string) => request<any[]>(`/api/v1/customers?businessId=${bizId}`),
  createCustomer: (body: any) => request<any>('/api/v1/customers', { method: 'POST', body: JSON.stringify(body) }),

  checkAvailability: (body: any) => request<any[]>('/api/v1/bookings/availability', { method: 'POST', body: JSON.stringify(body) }),
  listBookings: (bizId: string) => request<any[]>(`/api/v1/bookings?businessId=${bizId}`),
  createBooking: (body: any) => request<any>('/api/v1/bookings', { method: 'POST', body: JSON.stringify(body) }),
  cancelBooking: (id: string, body: any) => request<any>(`/api/v1/bookings/${id}/cancel`, { method: 'POST', body: JSON.stringify(body) }),

  listTickets: (bizId: string) => request<any[]>(`/api/v1/tickets?businessId=${bizId}`),
  createTicket: (body: any) => request<any>('/api/v1/tickets', { method: 'POST', body: JSON.stringify(body) }),
  updateTicket: (id: string, body: any) => request<any>(`/api/v1/tickets/${id}`, { method: 'PATCH', body: JSON.stringify(body) }),

  listConversations: (bizId: string) => request<any[]>(`/api/v1/conversations?businessId=${bizId}`),
  startConversation: (body: { businessId: string; customerId: string }) => request<any>('/api/v1/conversations', { method: 'POST', body: JSON.stringify(body) }),
  getConversation: (id: string, bizId: string) => request<any>(`/api/v1/conversations/${id}?businessId=${bizId}`),
  addMessage: (id: string, body: any) => request<any>(`/api/v1/conversations/${id}/messages`, { method: 'POST', body: JSON.stringify(body) }),
  updateConversationStatus: (id: string, body: { businessId: string; status: string }) => request<any>(`/api/v1/conversations/${id}/status`, { method: 'PATCH', body: JSON.stringify(body) }),
  aiReply: (id: string, body: { businessId: string; message: string }) => request<any>(`/api/v1/conversations/${id}/ai-reply`, { method: 'POST', body: JSON.stringify(body) }),
  listExecutions: (convId: string, bizId: string) => request<any[]>(`/api/v1/conversations/${convId}/executions?businessId=${bizId}`),

  listApprovals: (bizId: string, status?: string) => request<any[]>(`/api/v1/approvals?businessId=${bizId}${status ? `&status=${status}` : ''}`),
  decideApproval: (approvalId: string, body: { businessId: string; approved: boolean; note?: string }) =>
    request<any>(`/api/v1/approvals/${approvalId}/decide`, { method: 'POST', body: JSON.stringify(body) }),

  listDocuments: (bizId: string) => request<any[]>(`/api/v1/businesses/${bizId}/documents`),
  uploadDocument: (bizId: string, file: File, strategy: string) => {
    const fd = new FormData();
    fd.append('file', file);
    fd.append('chunkingStrategy', strategy);
    return request<any>(`/api/v1/businesses/${bizId}/documents`, { method: 'POST', body: fd });
  },
  reingestDocument: (bizId: string, docId: string) => request<any>(`/api/v1/businesses/${bizId}/documents/${docId}/reingest`, { method: 'POST' }),
  deleteDocument: (bizId: string, docId: string) => request<void>(`/api/v1/businesses/${bizId}/documents/${docId}`, { method: 'DELETE' }),
  searchKnowledge: (bizId: string, query: string, topK = 5) =>
    request<any>(`/api/v1/businesses/${bizId}/documents/search`, { method: 'POST', body: JSON.stringify({ query, topK }) }),

  getAnalytics: (bizId: string) => request<any>(`/api/v1/analytics/overview?businessId=${bizId}`),
  listAuditLogs: (bizId: string, action?: string) =>
    request<any[]>(`/api/v1/audit-logs?businessId=${bizId}${action ? `&action=${encodeURIComponent(action)}` : ''}`),
};
