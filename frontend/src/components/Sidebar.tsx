import React from 'react';
import { 
  Bot, 
  Settings, 
  Database, 
  MessagesSquare,
  Layers, 
  User as UserIcon,
  LogOut,
  X,
  KeyRound,
  LogIn,
  Plus,
  MessageSquare,
  FileText,
  Trash2,
  ShieldCheck,
  LayoutDashboard,
  Users,
  Cpu
} from 'lucide-react';
import type { DocumentMetadata, SystemStatus, User, Conversation } from '../types';
import type { AdminTab } from './AdminView';

interface SidebarProps {
  /** Trên mobile: thanh bên mở dạng ngăn kéo */
  mobileOpen?: boolean;
  onCloseMobile?: () => void;
  currentTab: 'chat' | 'docs' | 'admin';
  setCurrentTab: (tab: 'chat' | 'docs' | 'admin') => void;
  adminTab: AdminTab;
  setAdminTab: (tab: AdminTab) => void;
  documents: DocumentMetadata[];
  selectedDocId: string;
  setSelectedDocId: (id: string) => void;
  systemStatus: SystemStatus | null;
  onOpenSettings: () => void;
  currentUser: User | null;
  onOpenAuth: () => void;
  onLogout: () => void;
  onChangePassword: () => void;
  conversations: Conversation[];
  activeConversationId: string | null;
  onSelectConversation: (conv: Conversation) => void;
  onNewConversation: () => void;
  onDeleteConversation: (id: string, e: React.MouseEvent) => void;
}

export const Sidebar: React.FC<SidebarProps> = ({
  currentTab,
  setCurrentTab,
  adminTab,
  setAdminTab,
  documents,
  selectedDocId,
  setSelectedDocId,
  systemStatus,
  onOpenSettings,
  currentUser,
  onOpenAuth,
  onLogout,
  onChangePassword,
  conversations,
  activeConversationId,
  onSelectConversation,
  onNewConversation,
  onDeleteConversation,
  mobileOpen = false,
  onCloseMobile,
}) => {
  const isAdmin = currentUser?.role === 'ROLE_ADMIN';
  return (
    <aside
      className={`fixed inset-y-0 left-0 z-40 w-80 max-w-[85vw] bg-slate-950 md:bg-slate-950/80 border-r border-slate-800/80 flex flex-col h-dvh flex-shrink-0 transition-transform duration-200 md:static md:z-auto md:translate-x-0 md:h-full ${
        mobileOpen ? 'translate-x-0 shadow-2xl' : '-translate-x-full'
      }`}
    >
      {/* Brand Header */}
      <div className="p-4 border-b border-slate-800/80">
        <div className="flex items-center justify-between mb-3">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-indigo-600 flex items-center justify-center">
              <Bot className="w-5 h-5 text-white" />
            </div>
            <div>
              <div className="flex items-center gap-1.5">
                <h1 className="font-bold text-sm text-white tracking-tight">AI Doc Assistant</h1>
                <span className="text-[11px] uppercase font-bold px-1.5 py-0.2 rounded bg-indigo-500/20 text-indigo-300 border border-indigo-500/30">
                  RAG
                </span>
              </div>
              <p className="text-[11px] text-slate-400">Đồ án cơ sở 4 • Spring Boot</p>
            </div>
          </div>
          {onCloseMobile && (
            <button
              type="button"
              onClick={onCloseMobile}
              className="md:hidden p-1.5 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800"
              aria-label="Đóng menu"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>

        {/* User Profile Card */}
        {currentUser ? (
          <div className="p-2.5 rounded-xl bg-slate-900/90 border border-slate-800 flex items-center justify-between text-xs">
            <div className="flex items-center gap-2 truncate">
              <div className="w-7 h-7 rounded-lg bg-indigo-600/30 border border-indigo-500/40 flex items-center justify-center text-indigo-300 flex-shrink-0">
                <UserIcon className="w-3.5 h-3.5" />
              </div>
              <div className="truncate">
                <div className="font-semibold text-slate-200 truncate">{currentUser.fullName}</div>
                <div className="text-[11px] text-slate-400 font-mono flex items-center gap-1.5">
                  <span>@{currentUser.username}</span>
                  {isAdmin && (
                    <span className="px-1 rounded bg-amber-500/15 text-amber-300 border border-amber-500/30 font-sans font-semibold">ADMIN</span>
                  )}
                </div>
              </div>
            </div>
            <button
              onClick={onChangePassword}
              className="p-1.5 text-slate-400 hover:text-indigo-300 hover:bg-indigo-500/10 rounded-lg transition-colors flex-shrink-0"
              title="Đổi mật khẩu"
            >
              <KeyRound className="w-3.5 h-3.5" />
            </button>
            <button
              onClick={onLogout}
              className="p-1.5 text-slate-400 hover:text-rose-400 hover:bg-rose-500/10 rounded-lg transition-colors flex-shrink-0"
              title="Đăng xuất"
            >
              <LogOut className="w-3.5 h-3.5" />
            </button>
          </div>
        ) : (
          <button
            onClick={onOpenAuth}
            className="w-full py-2 px-3 rounded-xl bg-indigo-600/20 hover:bg-indigo-600/30 border border-indigo-500/30 text-indigo-300 text-xs font-semibold flex items-center justify-center gap-2 transition-all shadow-sm"
          >
            <LogIn className="w-3.5 h-3.5" />
            <span>Đăng nhập / Đăng ký cá nhân</span>
          </button>
        )}
      </div>

      {/* Primary Navigation Tabs */}
      {isAdmin ? (
        <div className="px-3 py-3 border-b border-slate-800/60 flex-1 overflow-y-auto">
          <div className="px-2 mb-2 text-[11px] font-semibold uppercase tracking-wider text-amber-400/80 flex items-center gap-1.5">
            <ShieldCheck className="w-3 h-3" />
            <span>Quản trị hệ thống</span>
          </div>
          <nav className="flex flex-col gap-1">
            {(
              [
                { id: 'overview', label: 'Tổng quan hệ thống', icon: <LayoutDashboard className="w-4 h-4" /> },
                { id: 'users', label: 'Quản lý người dùng', icon: <Users className="w-4 h-4" /> },
                { id: 'documents', label: 'Quản lý tài liệu', icon: <FileText className="w-4 h-4" /> },
                { id: 'ai', label: 'Cấu hình AI', icon: <Cpu className="w-4 h-4" /> },
              ] as { id: AdminTab; label: string; icon: React.ReactNode }[]
            ).map((item) => (
              <button
                key={item.id}
                onClick={() => setAdminTab(item.id)}
                className={`w-full flex items-center gap-3 px-3 py-2 rounded-xl text-xs font-medium transition-all ${
                  adminTab === item.id
                    ? 'bg-amber-500 text-slate-950'
                    : 'text-slate-400 hover:text-white hover:bg-slate-900/60'
                }`}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            ))}
          </nav>
          <p className="mt-4 px-2 text-[11px] text-slate-500 leading-relaxed">
            Tài khoản quản trị chỉ dùng để quản lý người dùng, tài liệu và cấu hình AI; không dùng chức năng hỏi đáp.
          </p>
        </div>
      ) : (
        <>
      <div className="px-3 py-2 border-b border-slate-800/60">
        <nav className="flex flex-col gap-1">
          <button
            onClick={() => setCurrentTab('chat')}
            className={`w-full flex items-center gap-3 px-3 py-2 rounded-xl text-xs font-medium transition-all ${
              currentTab === 'chat'
                ? 'bg-indigo-600 text-white'
                : 'text-slate-400 hover:text-white hover:bg-slate-900/60'
            }`}
          >
            <MessagesSquare className="w-4 h-4" />
            <span>Hỏi đáp tài liệu</span>
          </button>

          <button
            onClick={() => setCurrentTab('docs')}
            className={`w-full flex items-center justify-between px-3 py-2 rounded-xl text-xs font-medium transition-all ${
              currentTab === 'docs'
                ? 'bg-indigo-600 text-white'
                : 'text-slate-400 hover:text-white hover:bg-slate-900/60'
            }`}
          >
            <div className="flex items-center gap-3">
              <Database className="w-4 h-4" />
              <span>Tài liệu cá nhân</span>
            </div>
            <span className="text-[11px] px-2 py-0.5 rounded-full bg-slate-800/80 text-slate-300 border border-slate-700/50">
              {documents.length}
            </span>
          </button>

        </nav>
      </div>

      {/* Middle Scrollable Section: Conversations & Scope */}
      <div className="flex-1 overflow-y-auto px-3 py-2 space-y-4">
        {/* New Chat Button */}
        <button
          onClick={() => {
            onNewConversation();
            setCurrentTab('chat');
          }}
          className="w-full flex items-center justify-center gap-2 py-2 px-3 rounded-xl bg-slate-900 hover:bg-slate-800 border border-slate-700/70 text-slate-200 text-xs font-medium transition-all shadow-sm group"
        >
          <Plus className="w-3.5 h-3.5 text-indigo-400 group-hover:scale-110 transition-transform" />
          <span>Cuộc trò chuyện mới</span>
        </button>

        {/* Conversation History */}
        {conversations.length > 0 && (
          <div>
            <div className="px-2 mb-1.5 text-[11px] font-semibold uppercase tracking-wider text-slate-500">
              Lịch sử trao đổi ({conversations.length})
            </div>
            <div className="space-y-1">
              {conversations.map((conv) => (
                <div
                  key={conv.id}
                  onClick={() => {
                    onSelectConversation(conv);
                    setCurrentTab('chat');
                  }}
                  className={`w-full px-2.5 py-1.5 rounded-lg text-xs font-medium flex items-center justify-between cursor-pointer group transition-colors ${
                    activeConversationId === conv.id
                      ? 'bg-indigo-950/70 text-indigo-300 border border-indigo-800/60'
                      : 'text-slate-400 hover:text-slate-200 hover:bg-slate-900/40'
                  }`}
                >
                  <div className="flex items-center gap-2 truncate">
                    <MessageSquare className="w-3 h-3 flex-shrink-0 text-slate-500 group-hover:text-indigo-400" />
                    <span className="truncate text-[11px]">{conv.title || 'Hội thoại'}</span>
                  </div>
                  <button
                    onClick={(e) => onDeleteConversation(conv.id, e)}
                    className="opacity-0 group-hover:opacity-100 p-1 text-slate-500 hover:text-rose-400 transition-opacity"
                    title="Xóa cuộc trò chuyện này"
                  >
                    <Trash2 className="w-3 h-3" />
                  </button>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* Document Scope Filter */}
        <div>
          <div className="flex items-center justify-between px-2 mb-1.5">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-slate-500">
              Phạm vi tài liệu truy vấn
            </span>
            <span className="text-[11px] text-slate-400 font-mono">
              {documents.length} docs
            </span>
          </div>

          <div className="space-y-1">
            <button
              onClick={() => setSelectedDocId('')}
              className={`w-full text-left px-2.5 py-1.5 rounded-lg text-xs font-medium flex items-center justify-between transition-colors ${
                selectedDocId === ''
                  ? 'bg-indigo-950/70 text-indigo-300 border border-indigo-800/60'
                  : 'text-slate-400 hover:text-slate-200 hover:bg-slate-900/40'
              }`}
            >
              <div className="flex items-center gap-2 truncate">
                <Layers className="w-3.5 h-3.5 flex-shrink-0" />
                <span className="truncate text-[11px]">Tất cả tài liệu của tôi</span>
              </div>
              {selectedDocId === '' && <span className="w-1.5 h-1.5 rounded-full bg-indigo-400"></span>}
            </button>

            {documents.map((doc) => (
              <button
                key={doc.id}
                onClick={() => setSelectedDocId(doc.id)}
                className={`w-full text-left px-2.5 py-1.5 rounded-lg text-xs font-medium flex items-center justify-between transition-colors group ${
                  selectedDocId === doc.id
                    ? 'bg-indigo-950/70 text-indigo-300 border border-indigo-800/60'
                    : 'text-slate-400 hover:text-slate-200 hover:bg-slate-900/40'
                }`}
              >
                <div className="flex items-center gap-2 truncate">
                  <FileText className="w-3.5 h-3.5 flex-shrink-0 text-slate-500 group-hover:text-indigo-400" />
                  <span className="truncate text-[11px]" title={doc.filename}>{doc.filename}</span>
                </div>
                <span className="text-[11px] text-slate-500 font-mono ml-1">
                  {doc.chunkCount} đoạn
                </span>
              </button>
            ))}

            {documents.length === 0 && (
              <div className="p-3 text-center rounded-lg border border-dashed border-slate-800 text-slate-500 text-[11px]">
                Chưa có tài liệu nào. Hãy upload tài liệu để bắt đầu.
              </div>
            )}
          </div>
        </div>
      </div>

        </>
      )}

      {/* Footer Stats */}
      <div className="p-3 border-t border-slate-800/80 bg-slate-950/50">
        <div className={`grid ${isAdmin ? 'grid-cols-1' : 'grid-cols-2'} gap-2 mb-2 text-xs text-slate-400`}>
          {!isAdmin && (
            <div className="bg-slate-900/80 p-2 rounded-lg border border-slate-800/80">
              <div className="text-[11px] text-slate-500">Đoạn đã index</div>
              <div className="font-semibold text-slate-200 font-mono">
                {systemStatus?.totalChunks ?? 0}
              </div>
            </div>
          )}
          <div className="bg-slate-900/80 p-2 rounded-lg border border-slate-800/80">
            <div className="text-[11px] text-slate-500">Trạng thái AI</div>
            <div className={`font-semibold truncate ${systemStatus?.geminiConfigured ? 'text-emerald-400' : 'text-amber-400'}`}>
              {systemStatus?.geminiConfigured ? 'Sẵn sàng' : 'Offline RAG'}
            </div>
          </div>
        </div>

        <button
          onClick={onOpenSettings}
          className="w-full flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-lg text-xs text-slate-400 hover:text-white bg-slate-900 hover:bg-slate-800 border border-slate-800 transition-colors"
        >
          <Settings className="w-3.5 h-3.5" />
          <span>Trạng thái hệ thống</span>
        </button>
      </div>
    </aside>
  );
};
