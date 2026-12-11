import React, { useState, useEffect, useRef } from 'react';
import { Loader2, CheckCircle2, AlertCircle, Info, X, Menu, Bot } from 'lucide-react';
import { Sidebar } from './components/Sidebar';
import { ChatView } from './components/ChatView';
import { DocumentView } from './components/DocumentView';
import { ChunksModal } from './components/ChunksModal';
import { SettingsModal } from './components/SettingsModal';
import { AuthModal } from './components/AuthModal';
import { AdminView } from './components/AdminView';
import { ChangePasswordModal } from './components/ChangePasswordModal';
import type { AdminTab } from './components/AdminView';
import type {
  DocumentMetadata,
  ChatMessage,
  SystemStatus,
  Citation,
  User,
  ChatMode,
  Conversation
} from './types';
import { api, AUTH_EXPIRED_EVENT } from './api';

interface ToastState {
  type: 'success' | 'error' | 'info';
  text: string;
}

export const App: React.FC = () => {
  const [currentTab, setCurrentTab] = useState<'chat' | 'docs' | 'admin'>('chat');
  /** Thanh bên dạng ngăn kéo trên màn hình hẹp (mobile); luôn hiển thị từ md trở lên */
  const [isSidebarOpen, setIsSidebarOpen] = useState(false);
  const [adminTab, setAdminTab] = useState<AdminTab>('overview');
  const [currentUser, setCurrentUser] = useState<User | null>(null);
  const [isCheckingAuth, setIsCheckingAuth] = useState<boolean>(true);
  const [isAuthModalOpen, setIsAuthModalOpen] = useState<boolean>(false);

  const [documents, setDocuments] = useState<DocumentMetadata[]>([]);
  const [selectedDocId, setSelectedDocId] = useState<string>('');

  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeConversationId, setActiveConversationId] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [currentMode, setCurrentMode] = useState<ChatMode>('qa');

  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [systemStatus, setSystemStatus] = useState<SystemStatus | null>(null);
  const [isSettingsOpen, setIsSettingsOpen] = useState<boolean>(false);
  /** 'required' khi tài khoản quản trị còn dùng mật khẩu mặc định */
  const [passwordModal, setPasswordModal] = useState<'none' | 'optional' | 'required'>('none');
  const [viewingChunksDoc, setViewingChunksDoc] = useState<{ id: string; name: string } | null>(null);
  const [toast, setToast] = useState<ToastState | null>(null);

  const abortStreamRef = useRef<(() => void) | null>(null);
  // Lưu tạm câu trả lời đang stream để khi người dùng bấm Dừng vẫn lưu được phần đã sinh vào lịch sử
  const pendingSaveRef = useRef<((partial: boolean) => void) | null>(null);
  const toastTimerRef = useRef<number | null>(null);

  const showToast = (type: ToastState['type'], text: string) => {
    setToast({ type, text });
    if (toastTimerRef.current) {
      window.clearTimeout(toastTimerRef.current);
    }
    toastTimerRef.current = window.setTimeout(() => {
      setToast(null);
    }, 3500);
  };

  // Kiểm tra phiên đăng nhập hiện có khi mở ứng dụng (không tự động đăng nhập tài khoản mẫu)
  useEffect(() => {
    const token = localStorage.getItem('ai_doc_token');
    if (!token) {
      setIsCheckingAuth(false);
      return;
    }

    api.getMe()
      .then((user) => {
        setCurrentUser(user);
        localStorage.setItem('ai_doc_user', JSON.stringify(user));
        loadUserData(user);
        if (user.passwordChangeRequired) setPasswordModal('required');
      })
      .catch(() => {
        api.logout();
        setCurrentUser(null);
      })
      .finally(() => {
        setIsCheckingAuth(false);
      });
  }, []);

  // Phiên đăng nhập hết hạn / tài khoản bị xóa: mọi API trả 401 -> quay về màn hình đăng nhập
  useEffect(() => {
    const onExpired = () => {
      if (!localStorage.getItem('ai_doc_token')) return;
      abortActiveStream();
      api.logout();
      setCurrentUser(null);
      setDocuments([]);
      setConversations([]);
      setMessages([]);
      setSelectedDocId('');
      setActiveConversationId(null);
      showToast('error', 'Phiên đăng nhập đã hết hạn hoặc tài khoản không còn tồn tại. Vui lòng đăng nhập lại.');
    };
    window.addEventListener(AUTH_EXPIRED_EVENT, onExpired);
    return () => window.removeEventListener(AUTH_EXPIRED_EVENT, onExpired);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Tài khoản quản trị chỉ dùng trang quản trị: không tải tài liệu / hội thoại cá nhân
  const loadUserData = (user: User) => {
    loadStatus();
    if (user.role === 'ROLE_ADMIN') {
      setCurrentTab('admin');
      setAdminTab('overview');
      return;
    }
    setCurrentTab('chat');
    loadDocuments();
    loadConversations();
  };

  const loadDocuments = async () => {
    try {
      const docs = await api.getDocuments();
      setDocuments(docs);
    } catch (e) {
      console.warn('Could not load documents:', e);
    }
  };

  const loadConversations = async () => {
    try {
      const list = await api.getConversations();
      setConversations(list);
    } catch (e) {
      console.warn('Could not load conversations:', e);
    }
  };

  const loadStatus = async () => {
    try {
      const status = await api.getStatus();
      setSystemStatus(status);
    } catch (e) {
      console.warn('Could not load system status:', e);
    }
  };

  const abortActiveStream = () => {
    if (abortStreamRef.current) {
      abortStreamRef.current();
      abortStreamRef.current = null;
    }
    pendingSaveRef.current = null;
    setIsLoading(false);
  };

  // Switch Conversation
  const handleSelectConversation = (conv: Conversation) => {
    abortActiveStream();
    setActiveConversationId(conv.id);
    // Tài liệu gắn với hội thoại có thể đã bị xóa -> quay về phạm vi "Tất cả tài liệu"
    const docStillExists = conv.documentId && documents.some((d) => d.id === conv.documentId);
    setSelectedDocId(docStillExists ? conv.documentId! : '');
    setMessages((conv.messages || []).map((m) => ({ ...m, isStreaming: false })));
  };

  // Start New Conversation
  const handleNewConversation = () => {
    abortActiveStream();
    setActiveConversationId(null);
    setMessages([]);
  };

  const handleDeleteConversation = async (id: string, e: React.MouseEvent) => {
    e.stopPropagation();
    try {
      await api.deleteConversation(id);
      if (activeConversationId === id) {
        handleNewConversation();
      }
      await loadConversations();
      showToast('info', 'Đã xóa cuộc trò chuyện.');
    } catch (err) {
      showToast('error', 'Không thể xóa cuộc trò chuyện.');
    }
  };

  // Send Message with Streaming & Citations
  const handleSendMessage = async (text: string, mode: ChatMode) => {
    if (isLoading) return;

    if (!currentUser) {
      setIsAuthModalOpen(true);
      return;
    }

    const userMessage: ChatMessage = {
      id: Date.now().toString(),
      role: 'user',
      content: text,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      mode,
    };

    const assistantMsgId = (Date.now() + 1).toString();
    const placeholderAssistant: ChatMessage = {
      id: assistantMsgId,
      role: 'assistant',
      content: '',
      // undefined = đang tìm ngữ cảnh; mảng (kể cả rỗng) = đã nhận sự kiện citations
      citations: undefined,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      isStreaming: true,
      mode,
    };

    const updatedMessages = [...messages, userMessage, placeholderAssistant];
    setMessages(updatedMessages);
    setIsLoading(true);

    let accumulatedContent = '';
    let capturedCitations: Citation[] = [];
    let capturedModel: string | undefined;
    let saved = false;

    const conversationIdAtSend = activeConversationId;
    const persistConversation = async (finalMessages: ChatMessage[]) => {
      if (saved) return;
      saved = true;
      try {
        const title = conversationIdAtSend
          ? conversations.find((c) => c.id === conversationIdAtSend)?.title || text.substring(0, 30)
          : text.length > 35 ? text.substring(0, 35) + '...' : text;

        const savedConv = await api.saveConversation({
          id: conversationIdAtSend || undefined,
          title,
          documentId: selectedDocId || undefined,
          messages: finalMessages,
        });
        setActiveConversationId(savedConv.id);
        await loadConversations();
      } catch (err) {
        console.warn('Failed to save conversation:', err);
      }
    };

    const buildFinalMessages = (suffix = ''): ChatMessage[] =>
      updatedMessages.map((msg) =>
        msg.id === assistantMsgId
          ? {
              ...msg,
              content: accumulatedContent + suffix,
              citations: capturedCitations,
              modelUsed: capturedModel,
              isStreaming: false,
              statusNote: undefined,
            }
          : msg
      );

    pendingSaveRef.current = (partial: boolean) => {
      if (!accumulatedContent.trim()) return;
      persistConversation(buildFinalMessages(partial ? '\n\n_(Đã dừng sinh câu trả lời)_' : ''));
    };

    const historyPayload = messages
      .filter((m) => !m.isStreaming && m.content.trim().length > 0 && !m.content.startsWith('_Không nhận được nội dung'))
      .slice(-6)
      .map((m) => ({ role: m.role, content: m.content }));

    try {
      const abortFn = api.streamQuestion(
        text,
        selectedDocId || undefined,
        mode,
        {
          onCitations: (citations: Citation[]) => {
            capturedCitations = citations;
            setMessages((prev) =>
              prev.map((msg) =>
                msg.id === assistantMsgId ? { ...msg, citations } : msg
              )
            );
          },
          onToken: (token: string) => {
            accumulatedContent += token;
            setMessages((prev) =>
              prev.map((msg) =>
                msg.id === assistantMsgId
                  ? { ...msg, content: msg.content + token }
                  : msg
              )
            );
          },
          onStatus: (note: string) => {
            setMessages((prev) => prev.map((msg) => (msg.id === assistantMsgId ? { ...msg, statusNote: note } : msg)));
          },
          onMeta: (meta) => {
            capturedModel = meta.modelUsed || undefined;
            setMessages((prev) =>
              prev.map((msg) => (msg.id === assistantMsgId ? { ...msg, modelUsed: capturedModel } : msg))
            );
          },
          onDone: async () => {
            if (!accumulatedContent.trim()) {
              accumulatedContent = '_Không nhận được nội dung trả lời từ máy chủ. Vui lòng thử lại._';
            }
            const finalMessages = buildFinalMessages();
            setMessages(finalMessages);
            setIsLoading(false);
            abortStreamRef.current = null;
            pendingSaveRef.current = null;

            // Auto-save Conversation History
            await persistConversation(finalMessages);
          },
          onError: (errMsg: string) => {
            const errorNote = `\n\n> ⚠️ **Lỗi:** ${errMsg}`;
            setMessages((prev) =>
              prev.map((msg) =>
                msg.id === assistantMsgId
                  ? {
                      ...msg,
                      content: msg.content + errorNote,
                      isStreaming: false,
                    }
                  : msg
              )
            );
            setIsLoading(false);
            abortStreamRef.current = null;
            pendingSaveRef.current = null;
            if (accumulatedContent.trim()) {
              persistConversation(buildFinalMessages(errorNote));
            }
          },
        },
        historyPayload
      );

      abortStreamRef.current = abortFn;
    } catch (e: any) {
      setIsLoading(false);
    }
  };

  const handleStopStreaming = () => {
    if (abortStreamRef.current) {
      abortStreamRef.current();
      abortStreamRef.current = null;
    }
    if (pendingSaveRef.current) {
      pendingSaveRef.current(true);
      pendingSaveRef.current = null;
    }
    setMessages((prev) =>
      prev.map((m) => (m.isStreaming ? { ...m, isStreaming: false } : m))
    );
    setIsLoading(false);
    showToast('info', 'Đã dừng sinh câu trả lời.');
  };

  const handleUploadDocument = async (file: File) => {
    if (!currentUser) {
      setIsAuthModalOpen(true);
      return;
    }
    const uploaded = await api.uploadDocument(file);
    await loadDocuments();
    await loadStatus();
    showToast('success', `Đã tải lên và lập chỉ mục "${file.name}".`);
    pollDocumentInsights(uploaded.id);
  };

  // Tóm tắt & câu hỏi gợi ý được AI sinh ở nền sau khi upload: kiểm tra lại vài lần cho tới khi có
  const pollDocumentInsights = (docId: string, attempt = 0) => {
    if (attempt >= 12) return;
    window.setTimeout(async () => {
      try {
        const docs = await api.getDocuments();
        setDocuments(docs);
        const doc = docs.find((d) => d.id === docId);
        if (doc && (!doc.summary || doc.summary.startsWith('Đã đánh chỉ mục'))) {
          pollDocumentInsights(docId, attempt + 1);
        }
      } catch {
        // bỏ qua, lần tải trang sau sẽ cập nhật
      }
    }, 4000);
  };

  const handleDeleteDocument = async (id: string) => {
    await api.deleteDocument(id);
    if (selectedDocId === id) {
      setSelectedDocId('');
    }
    await loadDocuments();
    await loadStatus();
    showToast('info', 'Đã xóa tài liệu và toàn bộ vector liên quan.');
  };

  const handleSelectForChat = (id: string) => {
    setSelectedDocId(id);
    setCurrentTab('chat');
  };

  const handleViewChunks = (id: string, name: string) => {
    setViewingChunksDoc({ id, name });
  };

  const handleAuthSuccess = (user: User, action: 'login' | 'register') => {
    setCurrentUser(user);
    setIsAuthModalOpen(false);
    loadUserData(user);
    setPasswordModal(user.passwordChangeRequired ? 'required' : 'none');
    showToast(
      'success',
      action === 'register'
        ? `Chào mừng ${user.fullName}! Tài khoản đã được tạo thành công.`
        : `Đăng nhập thành công. Xin chào ${user.fullName}!`
    );
  };

  const handleLogout = () => {
    abortActiveStream();
    api.logout();
    setCurrentUser(null);
    setDocuments([]);
    setConversations([]);
    setMessages([]);
    setSelectedDocId('');
    setActiveConversationId(null);
    setCurrentTab('chat');
    setPasswordModal('none');
    setIsSidebarOpen(false);
    showToast('info', 'Bạn đã đăng xuất.');
  };

  if (isCheckingAuth) {
    return (
      <div className="h-dvh w-full bg-slate-950 flex flex-col items-center justify-center text-slate-300 gap-3">
        <Loader2 className="w-8 h-8 text-indigo-500 animate-spin" />
        <p className="text-xs text-slate-400">Đang kiểm tra phiên đăng nhập...</p>
      </div>
    );
  }

  if (!currentUser) {
    return (
      <>
        <AuthModal mode="page" onSuccess={handleAuthSuccess} />
        {toast && (
          <div
            role="status"
            aria-live="polite"
            className="fixed top-3 left-3 right-3 sm:left-auto sm:top-4 sm:right-4 sm:max-w-sm z-[60] flex items-center gap-2.5 px-4 py-3 rounded-xl bg-slate-900 border border-slate-700 text-xs text-slate-200 shadow-2xl"
          >
            <Info className="w-4 h-4 text-indigo-400" />
            <span>{toast.text}</span>
          </div>
        )}
      </>
    );
  }

  const isAdmin = currentUser.role === 'ROLE_ADMIN';

  return (
    <div className="flex h-dvh w-full overflow-hidden bg-slate-950 font-sans text-slate-100 select-none">
      {/* Toast Banner */}
      {toast && (
        <div
          role="status"
          aria-live="polite"
          // Desktop: nằm dưới thanh header (cao 64px) để không che các nút chế độ hỏi đáp
          className={`fixed top-3 left-3 right-3 sm:left-auto sm:top-20 sm:right-6 sm:max-w-sm z-[60] flex items-center gap-2.5 px-4 py-3 rounded-xl border text-xs shadow-2xl animate-fade-in ${
            toast.type === 'success'
              ? 'bg-emerald-950/90 border-emerald-500/40 text-emerald-200'
              : toast.type === 'error'
              ? 'bg-rose-950/90 border-rose-500/40 text-rose-200'
              : 'bg-slate-900/95 border-slate-700 text-slate-200'
          }`}
        >
          {toast.type === 'success' ? (
            <CheckCircle2 className="w-4 h-4 text-emerald-400 flex-shrink-0" />
          ) : toast.type === 'error' ? (
            <AlertCircle className="w-4 h-4 text-rose-400 flex-shrink-0" />
          ) : (
            <Info className="w-4 h-4 text-indigo-400 flex-shrink-0" />
          )}
          <span>{toast.text}</span>
          <button
            type="button"
            onClick={() => setToast(null)}
            className="text-slate-400 hover:text-white ml-1"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Lớp nền khi mở thanh bên trên mobile */}
      {isSidebarOpen && (
        <div className="fixed inset-0 z-30 bg-black/60 md:hidden" onClick={() => setIsSidebarOpen(false)} />
      )}

      {/* Sidebar */}
      <Sidebar
        mobileOpen={isSidebarOpen}
        onCloseMobile={() => setIsSidebarOpen(false)}
        currentTab={currentTab}
        setCurrentTab={(t) => {
          setCurrentTab(t);
          setIsSidebarOpen(false);
        }}
        adminTab={adminTab}
        setAdminTab={(t) => {
          setAdminTab(t);
          setIsSidebarOpen(false);
        }}
        documents={documents}
        selectedDocId={selectedDocId}
        setSelectedDocId={setSelectedDocId}
        systemStatus={systemStatus}
        onOpenSettings={() => setIsSettingsOpen(true)}
        currentUser={currentUser}
        onOpenAuth={() => setIsAuthModalOpen(true)}
        onLogout={handleLogout}
        onChangePassword={() => setPasswordModal('optional')}
        conversations={conversations}
        activeConversationId={activeConversationId}
        onSelectConversation={(c) => {
          handleSelectConversation(c);
          setIsSidebarOpen(false);
        }}
        onNewConversation={() => {
          handleNewConversation();
          setIsSidebarOpen(false);
        }}
        onDeleteConversation={handleDeleteConversation}
      />

      {/* Main Content Area */}
      <main className="flex-1 flex flex-col min-w-0 overflow-hidden">
        {/* Thanh trên cùng cho mobile: mở thanh bên */}
        <div className="md:hidden flex items-center gap-2 h-12 px-3 border-b border-slate-800/80 bg-slate-950/90 flex-shrink-0">
          <button
            type="button"
            onClick={() => setIsSidebarOpen(true)}
            className="p-2 -ml-1 rounded-lg text-slate-300 hover:bg-slate-800"
            aria-label="Mở menu"
          >
            <Menu className="w-5 h-5" />
          </button>
          <Bot className="w-4 h-4 text-indigo-400" />
          <span className="text-sm font-semibold text-white truncate">
            {isAdmin
              ? 'Quản trị hệ thống'
              : currentTab === 'docs'
                ? 'Tài liệu cá nhân'
                : 'Hỏi đáp tài liệu'}
          </span>
        </div>
        <div className="flex-1 flex min-h-0 overflow-hidden">
        {isAdmin && (
          <AdminView
            currentUser={currentUser}
            tab={adminTab}
            onToast={showToast}
            onConfigChanged={loadStatus}
          />
        )}

        {!isAdmin && currentTab === 'chat' && (
          <ChatView
            messages={messages}
            onSendMessage={handleSendMessage}
            onClearChat={handleNewConversation}
            isLoading={isLoading}
            onStopStreaming={handleStopStreaming}
            documents={documents}
            selectedDocId={selectedDocId}
            setSelectedDocId={setSelectedDocId}
            currentMode={currentMode}
            setCurrentMode={setCurrentMode}
            systemStatus={systemStatus}
            onOpenSettings={() => setIsSettingsOpen(true)}
            onGoToDocs={() => setCurrentTab('docs')}
          />
        )}

        {!isAdmin && currentTab === 'docs' && (
          <DocumentView
            documents={documents}
            onUpload={handleUploadDocument}
            onDelete={handleDeleteDocument}
            onSelectForChat={handleSelectForChat}
            onViewChunks={handleViewChunks}
          />
        )}
        </div>
      </main>

      {/* Chunks Explorer Modal */}
      {viewingChunksDoc && (
        <ChunksModal
          documentId={viewingChunksDoc.id}
          documentName={viewingChunksDoc.name}
          onClose={() => setViewingChunksDoc(null)}
        />
      )}

      {/* System Settings Modal */}
      {isSettingsOpen && (
        <SettingsModal
          systemStatus={systemStatus}
          onClose={() => setIsSettingsOpen(false)}
          onRefreshStatus={loadStatus}
        />
      )}

      {/* Đổi mật khẩu */}
      {passwordModal !== 'none' && (
        <ChangePasswordModal
          required={passwordModal === 'required'}
          onClose={() => {
            if (passwordModal === 'required') {
              showToast('info', 'Nhớ đổi mật khẩu quản trị mặc định sớm (biểu tượng chìa khóa cạnh tên tài khoản).');
            }
            setPasswordModal('none');
          }}
          onChanged={() => {
            setPasswordModal('none');
            setCurrentUser((u) => {
              if (!u) return u;
              const updated = { ...u, passwordChangeRequired: false };
              localStorage.setItem('ai_doc_user', JSON.stringify(updated));
              return updated;
            });
            showToast('success', 'Đổi mật khẩu thành công.');
          }}
        />
      )}

      {/* Auth Modal (fallback) */}
      {isAuthModalOpen && (
        <AuthModal
          mode="modal"
          onSuccess={handleAuthSuccess}
          onClose={() => setIsAuthModalOpen(false)}
        />
      )}
    </div>
  );
};

export default App;
