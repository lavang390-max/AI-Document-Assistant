import type { 
  DocumentMetadata, 
  DocumentChunk, 
  Citation, 
  SystemStatus, 
  User, 
  AuthResponse, 
  ChatMode, 
  Conversation,
  GeminiTestResult,
  AdminStats,
  AdminUser,
  AdminDocument
} from './types';

const API_BASE = '/api';

/** Sự kiện phát ra khi máy chủ trả 401 (token hết hạn / tài khoản đã bị xóa) để App đưa người dùng về trang đăng nhập. */
export const AUTH_EXPIRED_EVENT = 'ai-doc-auth-expired';

/** fetch kèm xử lý chung: 401 với một phiên đang đăng nhập -> phát sự kiện hết phiên. */
async function authFetch(input: string, init?: RequestInit): Promise<Response> {
  const res = await fetch(input, init);
  if (res.status === 401 && localStorage.getItem('ai_doc_token')) {
    window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT));
  }
  return res;
}

async function readError(res: Response, fallback: string): Promise<string> {
  const data = await res.json().catch(() => null);
  return (data && (data.error || data.message)) || fallback;
}

async function adminRequest<T>(path: string, init: RequestInit = {}, fallback = 'Lỗi thao tác quản trị'): Promise<T> {
  const res = await authFetch(`${API_BASE}/admin${path}`, {
    ...init,
    headers: {
      ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      ...getAuthHeader(),
      ...(init.headers || {}),
    },
  });
  if (!res.ok) {
    throw new Error(await readError(res, fallback));
  }
  return res.json();
}

function getAuthHeader(): Record<string, string> {
  const token = localStorage.getItem('ai_doc_token');
  return token ? { Authorization: `Bearer ${token}` } : {};
}

export const api = {
  // Auth
  async login(username: string, password: string): Promise<AuthResponse> {
    const res = await fetch(`${API_BASE}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({ error: 'Đăng nhập thất bại' }));
      throw new Error(err.error || 'Đăng nhập thất bại');
    }
    const data: AuthResponse = await res.json();
    localStorage.setItem('ai_doc_token', data.token);
    localStorage.setItem('ai_doc_user', JSON.stringify(data));
    return data;
  },

  async register(username: string, password: string, fullName: string, email?: string): Promise<AuthResponse> {
    const res = await fetch(`${API_BASE}/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password, fullName, email }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({ error: 'Đăng ký thất bại' }));
      throw new Error(err.error || 'Đăng ký thất bại');
    }
    const data: AuthResponse = await res.json();
    localStorage.setItem('ai_doc_token', data.token);
    localStorage.setItem('ai_doc_user', JSON.stringify(data));
    return data;
  },

  logout(): void {
    localStorage.removeItem('ai_doc_token');
    localStorage.removeItem('ai_doc_user');
  },

  getCurrentStoredUser(): User | null {
    const str = localStorage.getItem('ai_doc_user');
    if (!str) return null;
    try {
      return JSON.parse(str);
    } catch {
      return null;
    }
  },

  async changePassword(currentPassword: string, newPassword: string): Promise<{ message: string }> {
    const res = await authFetch(`${API_BASE}/auth/password`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', ...getAuthHeader() },
      body: JSON.stringify({ currentPassword, newPassword }),
    });
    if (!res.ok) throw new Error(await readError(res, 'Không thể đổi mật khẩu'));
    return res.json();
  },

  async getMe(): Promise<User> {
    const res = await authFetch(`${API_BASE}/auth/me`, {
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) throw new Error('Chưa đăng nhập');
    return res.json();
  },

  // Documents
  async getDocuments(): Promise<DocumentMetadata[]> {
    const res = await authFetch(`${API_BASE}/documents`, {
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) throw new Error('Không thể tải danh sách tài liệu');
    return res.json();
  },

  async uploadDocument(file: File): Promise<DocumentMetadata> {
    const formData = new FormData();
    formData.append('file', file);
    const res = await authFetch(`${API_BASE}/documents/upload`, {
      method: 'POST',
      headers: { ...getAuthHeader() },
      body: formData,
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({ error: 'Upload thất bại' }));
      throw new Error(err.error || 'Upload thất bại');
    }
    return res.json();
  },

  async deleteDocument(id: string): Promise<void> {
    const res = await authFetch(`${API_BASE}/documents/${id}`, {
      method: 'DELETE',
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) throw new Error('Không thể xóa tài liệu');
  },

  async getDocumentChunks(id: string): Promise<DocumentChunk[]> {
    const res = await authFetch(`${API_BASE}/documents/${id}/chunks`, {
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) throw new Error('Không thể tải các đoạn văn bản của tài liệu');
    return res.json();
  },

  // Chat Q&A
  async askQuestion(
    message: string,
    documentId?: string,
    mode?: ChatMode,
    conversationHistory?: { role: string; content: string }[]
  ): Promise<{
    answer: string;
    citations: Citation[];
    modelUsed: string;
    executionTimeMs: number;
  }> {
    const res = await authFetch(`${API_BASE}/chat`, {
      method: 'POST',
      headers: { 
        'Content-Type': 'application/json',
        ...getAuthHeader(),
      },
      body: JSON.stringify({
        message,
        documentId: documentId || null,
        mode: mode || 'qa',
        conversationHistory: conversationHistory || [],
      }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({ error: 'Lỗi gọi API chat' }));
      throw new Error(err.error || 'Lỗi xử lý câu hỏi');
    }
    return res.json();
  },

  // Streaming Chat via SSE
  streamQuestion(
    message: string,
    documentId: string | undefined,
    mode: ChatMode | undefined,
    callbacks: {
      onCitations: (citations: Citation[]) => void;
      onToken: (token: string) => void;
      onDone: () => void;
      onError: (err: string) => void;
      onMeta?: (meta: { modelUsed?: string; contextFound?: boolean }) => void;
      onStatus?: (message: string) => void;
    },
    conversationHistory?: { role: string; content: string }[]
  ): () => void {
    const controller = new AbortController();
    let doneNotified = false;
    const notifyDone = () => {
      if (!doneNotified) {
        doneNotified = true;
        callbacks.onDone();
      }
    };

    authFetch(`${API_BASE}/chat/stream`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        ...getAuthHeader(),
      },
      body: JSON.stringify({
        message,
        documentId: documentId || null,
        mode: mode || 'qa',
        conversationHistory: conversationHistory || [],
      }),
      signal: controller.signal,
    })
      .then(async (response) => {
        if (!response.ok) {
          if (response.status === 401 || response.status === 403) {
            throw new Error('Phiên đăng nhập đã hết hạn. Vui lòng đăng xuất và đăng nhập lại.');
          }
          throw new Error(await readError(response, 'Máy chủ phản hồi lỗi ' + response.status));
        }
        const reader = response.body?.getReader();
        if (!reader) throw new Error('Không thể đọc SSE stream');

        const decoder = new TextDecoder();
        let buffer = '';
        let currentEvent = 'token';
        let streamFailed = false;

        while (true) {
          const { done, value } = await reader.read();
          if (done) break;

          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split('\n');
          buffer = lines.pop() || '';

          for (const rawLine of lines) {
            const line = rawLine.replace(/\r$/, '');
            if (line.trim() === '') {
              currentEvent = 'token';
              continue;
            }
            if (line.startsWith('event:')) {
              currentEvent = line.substring(6).trim();
            } else if (line.startsWith('data:')) {
              let data = line.substring(5);
              if (data.startsWith(' ')) data = data.substring(1);

              if (currentEvent === 'citations') {
                try {
                  const citations = JSON.parse(data.trim());
                  callbacks.onCitations(citations);
                } catch (e) {
                  console.error('Failed to parse citations', e);
                }
              } else if (currentEvent === 'token') {
                try {
                  const parsed = JSON.parse(data);
                  if (typeof parsed?.text === 'string') {
                    callbacks.onToken(parsed.text);
                    continue;
                  }
                } catch {
                  // fallback plain text
                }
                callbacks.onToken(data);
              } else if (currentEvent === 'meta') {
                try {
                  callbacks.onMeta?.(JSON.parse(data.trim()));
                } catch {
                  // ignore malformed meta
                }
              } else if (currentEvent === 'status') {
                try {
                  const parsed = JSON.parse(data.trim());
                  if (parsed?.message) callbacks.onStatus?.(parsed.message);
                } catch {
                  // ignore malformed status
                }
              } else if (currentEvent === 'done') {
                notifyDone();
              } else if (currentEvent === 'error') {
                let message = data.trim();
                try {
                  const parsed = JSON.parse(message);
                  if (parsed?.message) message = parsed.message;
                } catch {
                  // plain text error
                }
                streamFailed = true;
                callbacks.onError(message);
              }
            }
          }
        }
        if (!streamFailed) notifyDone();
      })
      .catch((err) => {
        if (err.name !== 'AbortError') {
          callbacks.onError(err.message);
        }
      });

    return () => controller.abort();
  },

  // Conversations
  async getConversations(): Promise<Conversation[]> {
    const res = await authFetch(`${API_BASE}/conversations`, {
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) return [];
    return res.json();
  },

  async saveConversation(conv: Partial<Conversation>): Promise<Conversation> {
    const res = await authFetch(`${API_BASE}/conversations`, {
      method: 'POST',
      headers: { 
        'Content-Type': 'application/json',
        ...getAuthHeader(),
      },
      body: JSON.stringify(conv),
    });
    if (!res.ok) throw new Error('Lỗi lưu lịch sử hội thoại');
    return res.json();
  },

  async deleteConversation(id: string): Promise<void> {
    await authFetch(`${API_BASE}/conversations/${id}`, {
      method: 'DELETE',
      headers: { ...getAuthHeader() },
    });
  },

  // Config & Status
  async getStatus(): Promise<SystemStatus> {
    const res = await authFetch(`${API_BASE}/config`, {
      headers: { ...getAuthHeader() },
    });
    if (!res.ok) throw new Error('Không thể kết nối đến máy chủ Backend');
    return res.json();
  },

  async updateApiKey(apiKey: string): Promise<void> {
    const res = await authFetch(`${API_BASE}/config/api-key`, {
      method: 'POST',
      headers: { 
        'Content-Type': 'application/json',
        ...getAuthHeader(),
      },
      body: JSON.stringify({ apiKey }),
    });
    if (!res.ok) throw new Error(await readError(res, 'Lỗi cập nhật API Key'));
  },

  async updateModel(model: string, thinkingLevel?: string): Promise<void> {
    const res = await authFetch(`${API_BASE}/config/model`, {
      method: 'POST',
      headers: { 
        'Content-Type': 'application/json',
        ...getAuthHeader(),
      },
      body: JSON.stringify({ model, thinkingLevel }),
    });
    if (!res.ok) throw new Error(await readError(res, 'Lỗi đổi mô hình'));
  },

  async testGeminiConnection(): Promise<GeminiTestResult> {
    const res = await authFetch(`${API_BASE}/config/test`, {
      method: 'POST',
      headers: {
        ...getAuthHeader(),
      },
    });
    if (!res.ok) throw new Error('Không thể kiểm tra kết nối Gemini');
    return res.json();
  },

  // Admin
  getAdminStats(): Promise<AdminStats> {
    return adminRequest<AdminStats>('/stats', {}, 'Không thể tải thống kê hệ thống');
  },

  getAdminUsers(): Promise<AdminUser[]> {
    return adminRequest<AdminUser[]>('/users', {}, 'Không thể tải danh sách người dùng');
  },

  updateUserRole(id: string, role: string): Promise<AdminUser> {
    return adminRequest<AdminUser>(`/users/${id}/role`, { method: 'PUT', body: JSON.stringify({ role }) }, 'Không thể đổi vai trò');
  },

  resetUserPassword(id: string, password: string): Promise<{ message: string }> {
    return adminRequest(`/users/${id}/password`, { method: 'PUT', body: JSON.stringify({ password }) }, 'Không thể đặt lại mật khẩu');
  },

  deleteUser(id: string): Promise<{ message: string; deletedDocuments: number; deletedConversations: number }> {
    return adminRequest(`/users/${id}`, { method: 'DELETE' }, 'Không thể xóa người dùng');
  },

  getAdminDocuments(): Promise<AdminDocument[]> {
    return adminRequest<AdminDocument[]>('/documents', {}, 'Không thể tải danh sách tài liệu');
  },

  adminDeleteDocument(id: string): Promise<{ message: string }> {
    return adminRequest(`/documents/${id}`, { method: 'DELETE' }, 'Không thể xóa tài liệu');
  },

  reindexEmbeddings(): Promise<{ message: string; reindexed: number }> {
    return adminRequest('/reindex', { method: 'POST' }, 'Không thể lập chỉ mục lại');
  },
};
