import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useEscapeKey, backdropDismiss } from '../useDismiss';
import {
  ShieldCheck,
  Users,
  FileText,
  Cpu,
  LayoutDashboard,
  RefreshCw,
  Loader2,
  Trash2,
  KeyRound,
  Search,
  HardDrive,
  MessageSquare,
  Layers,
  AlertTriangle,
  CheckCircle2,
  Zap,
  Save,
  UserCog,
  X,
} from 'lucide-react';
import type { AdminStats, AdminUser, AdminDocument, User, GeminiTestResult } from '../types';
import { api } from '../api';

interface AdminViewProps {
  currentUser: User;
  tab: AdminTab;
  onToast: (type: 'success' | 'error' | 'info', text: string) => void;
  onConfigChanged: () => void;
}

export type AdminTab = 'overview' | 'users' | 'documents' | 'ai';

const formatBytes = (bytes: number) => {
  if (!bytes) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let i = 0;
  let v = bytes;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
};

const formatDate = (iso?: string | null) => {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return d.toLocaleString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' });
};

const THINKING_LEVELS = ['MINIMAL', 'LOW', 'MEDIUM', 'HIGH'];
const MODEL_PRESETS = ['gemini-3.8-flash', 'gemini-3.7-flash', 'gemini-3.6-flash', 'gemini-3.5-flash', 'gemini-3.5-flash-lite', 'gemini-3.1-flash-lite'];

export const AdminView: React.FC<AdminViewProps> = ({ currentUser, tab, onToast, onConfigChanged }) => {
  const [stats, setStats] = useState<AdminStats | null>(null);
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [documents, setDocuments] = useState<AdminDocument[]>([]);
  const [isLoading, setIsLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const [userQuery, setUserQuery] = useState('');
  const [docQuery, setDocQuery] = useState('');

  const [confirm, setConfirm] = useState<{ title: string; message: string; action: () => Promise<void> } | null>(null);
  const [passwordTarget, setPasswordTarget] = useState<AdminUser | null>(null);
  const [newPassword, setNewPassword] = useState('');

  // AI config form
  const [model, setModel] = useState('');
  const [thinkingLevel, setThinkingLevel] = useState('HIGH');
  const [apiKey, setApiKey] = useState('');
  const [isSavingModel, setIsSavingModel] = useState(false);
  const [isSavingKey, setIsSavingKey] = useState(false);
  const [isTesting, setIsTesting] = useState(false);
  const [testResult, setTestResult] = useState<GeminiTestResult | null>(null);
  const [isReindexing, setIsReindexing] = useState(false);

  const loadAll = useCallback(async () => {
    setIsLoading(true);
    setLoadError(null);
    try {
      const [s, u, d] = await Promise.all([api.getAdminStats(), api.getAdminUsers(), api.getAdminDocuments()]);
      setStats(s);
      setUsers(u);
      setDocuments(d);
      setModel((prev) => prev || s.ai.model);
      setThinkingLevel((s.ai.thinkingLevel || 'HIGH').toUpperCase());
    } catch (e: any) {
      setLoadError(e.message || 'Không thể tải dữ liệu quản trị');
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const filteredUsers = useMemo(() => {
    const q = userQuery.trim().toLowerCase();
    if (!q) return users;
    return users.filter(
      (u) =>
        u.username.toLowerCase().includes(q) ||
        (u.fullName || '').toLowerCase().includes(q) ||
        (u.email || '').toLowerCase().includes(q)
    );
  }, [users, userQuery]);

  const filteredDocs = useMemo(() => {
    const q = docQuery.trim().toLowerCase();
    if (!q) return documents;
    return documents.filter(
      (d) =>
        d.filename.toLowerCase().includes(q) ||
        d.ownerUsername.toLowerCase().includes(q) ||
        (d.fileType || '').toLowerCase().includes(q)
    );
  }, [documents, docQuery]);

  const runAction = async (id: string, fn: () => Promise<string | void>) => {
    setBusyId(id);
    try {
      const msg = await fn();
      if (msg) onToast('success', msg);
      await loadAll();
    } catch (e: any) {
      onToast('error', e.message || 'Thao tác thất bại');
    } finally {
      setBusyId(null);
    }
  };

  const handleToggleRole = (u: AdminUser) => {
    const nextRole = u.role === 'ROLE_ADMIN' ? 'ROLE_USER' : 'ROLE_ADMIN';
    setConfirm({
      title: nextRole === 'ROLE_ADMIN' ? 'Cấp quyền quản trị' : 'Thu hồi quyền quản trị',
      message:
        nextRole === 'ROLE_ADMIN'
          ? `Cấp quyền quản trị cho "${u.username}"? Tài khoản này sẽ chỉ dùng để quản trị hệ thống (xem người dùng, tài liệu, đổi cấu hình AI) và không còn dùng được chức năng tải tài liệu / hỏi đáp cho tới khi bị thu hồi quyền.`
          : `Thu hồi quyền quản trị của "${u.username}"?`,
      action: () =>
        runAction(u.id, async () => {
          await api.updateUserRole(u.id, nextRole);
          return `Đã cập nhật vai trò của ${u.username}.`;
        }),
    });
  };

  const handleDeleteUser = (u: AdminUser) => {
    setConfirm({
      title: 'Xóa người dùng',
      message: `Xóa vĩnh viễn tài khoản "${u.username}" cùng ${u.documentCount} tài liệu và ${u.conversationCount} cuộc hội thoại? Thao tác này không thể hoàn tác.`,
      action: () =>
        runAction(u.id, async () => {
          const res = await api.deleteUser(u.id);
          return res.message;
        }),
    });
  };

  const handleDeleteDocument = (d: AdminDocument) => {
    setConfirm({
      title: 'Xóa tài liệu',
      message: `Xóa vĩnh viễn tài liệu "${d.filename}" của @${d.ownerUsername} cùng toàn bộ vector chỉ mục? Thao tác này không thể hoàn tác.`,
      action: () =>
        runAction(d.id, async () => {
          const res = await api.adminDeleteDocument(d.id);
          return res.message;
        }),
    });
  };

  const handleResetPassword = async () => {
    if (!passwordTarget) return;
    if (newPassword.length < 6) {
      onToast('error', 'Mật khẩu mới tối thiểu 6 ký tự.');
      return;
    }
    const target = passwordTarget;
    setPasswordTarget(null);
    await runAction(target.id, async () => {
      await api.resetUserPassword(target.id, newPassword);
      return `Đã đặt lại mật khẩu cho ${target.username}.`;
    });
    setNewPassword('');
  };

  const handleSaveModel = async () => {
    setIsSavingModel(true);
    try {
      await api.updateModel(model.trim(), thinkingLevel);
      onToast('success', `Đã chuyển sang model ${model.trim()} (suy luận ${thinkingLevel}).`);
      onConfigChanged();
      await loadAll();
    } catch (e: any) {
      onToast('error', e.message);
    } finally {
      setIsSavingModel(false);
    }
  };

  const handleClearKey = () => {
    setConfirm({
      title: 'Xóa Google Gemini API Key',
      message: 'Xóa API Key đang dùng? Hệ thống sẽ chuyển sang chế độ Offline (chỉ trích xuất đoạn văn, không tổng hợp câu trả lời bằng AI) cho tới khi nhập key mới.',
      action: () => saveKey(''),
    });
  };

  const handleSaveKey = () => saveKey(apiKey.trim());

  const saveKey = async (value: string) => {
    setIsSavingKey(true);
    try {
      await api.updateApiKey(value);
      setApiKey('');
      onToast('success', value ? 'Đã cập nhật Google Gemini API Key.' : 'Đã xóa API Key, hệ thống chuyển sang chế độ Offline.');
      onConfigChanged();
      await loadAll();
    } catch (e: any) {
      onToast('error', e.message);
    } finally {
      setIsSavingKey(false);
    }
  };

  const handleTest = async () => {
    setIsTesting(true);
    setTestResult(null);
    try {
      setTestResult(await api.testGeminiConnection());
      await loadAll();
    } catch (e: any) {
      onToast('error', e.message);
    } finally {
      setIsTesting(false);
    }
  };

  const handleReindex = async () => {
    setIsReindexing(true);
    try {
      const res = await api.reindexEmbeddings();
      onToast(res.reindexed > 0 ? 'success' : 'info', res.message);
      await loadAll();
    } catch (e: any) {
      onToast('error', e.message);
    } finally {
      setIsReindexing(false);
    }
  };

  const tabs: { id: AdminTab; label: string; icon: React.ReactNode; count?: number }[] = [
    { id: 'overview', label: 'Tổng quan', icon: <LayoutDashboard className="w-3.5 h-3.5" /> },
    { id: 'users', label: 'Người dùng', icon: <Users className="w-3.5 h-3.5" />, count: users.length },
    { id: 'documents', label: 'Tài liệu', icon: <FileText className="w-3.5 h-3.5" />, count: documents.length },
    { id: 'ai', label: 'Cấu hình AI', icon: <Cpu className="w-3.5 h-3.5" /> },
  ];

  const maxUpload = Math.max(1, ...(stats?.uploadsLast7Days.map((d) => d.count) || [1]));
  const maxType = Math.max(1, ...Object.values(stats?.documentsByType || { x: 1 }));

  return (
    <div className="flex-1 flex flex-col h-full min-h-0 min-w-0 bg-slate-900/50 select-text">
      {/* Header */}
      <header className="flex min-h-14 md:min-h-16 py-2 border-b border-slate-800/80 px-3 md:px-6 flex-wrap items-center justify-between gap-2 bg-slate-950/40 flex-shrink-0">
        <div className="flex items-center gap-3">
          <div className="w-9 h-9 rounded-xl bg-amber-500/10 border border-amber-500/30 flex items-center justify-center">
            <ShieldCheck className="w-5 h-5 text-amber-400" />
          </div>
          <div>
            <h1 className="text-sm font-bold text-white">Quản trị hệ thống</h1>
            <p className="text-[11px] text-slate-400 whitespace-nowrap">Xin chào {currentUser.fullName} • Quyền quản trị viên</p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <span className="text-xs text-slate-400 hidden md:inline">
            {tabs.find((t) => t.id === tab)?.label}
            {tabs.find((t) => t.id === tab)?.count !== undefined ? ` (${tabs.find((t) => t.id === tab)?.count})` : ''}
          </span>
          <button
            onClick={loadAll}
            disabled={isLoading}
            className="p-2 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 transition-colors disabled:opacity-50"
            title="Tải lại dữ liệu"
          >
            <RefreshCw className={`w-4 h-4 ${isLoading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto p-3 md:p-6">
        {loadError && (
          <div className="mb-4 p-3.5 rounded-xl bg-rose-500/10 border border-rose-500/30 flex items-center gap-2.5 text-rose-300 text-xs">
            <AlertTriangle className="w-4 h-4 flex-shrink-0" />
            <span>{loadError}</span>
          </div>
        )}

        {isLoading && !stats && (
          <div className="h-64 flex items-center justify-center text-slate-400 text-xs gap-2">
            <Loader2 className="w-5 h-5 animate-spin text-amber-400" />
            <span>Đang tải dữ liệu quản trị...</span>
          </div>
        )}

        {/* ============== OVERVIEW ============== */}
        {tab === 'overview' && stats && (
          <div className="space-y-5 max-w-6xl mx-auto">
            <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
              <StatCard icon={<Users className="w-4 h-4" />} label="Người dùng" value={stats.totalUsers} hint={`${stats.totalAdmins} quản trị viên`} color="indigo" />
              <StatCard icon={<FileText className="w-4 h-4" />} label="Tài liệu" value={stats.totalDocuments} hint={formatBytes(stats.totalStorageBytes)} color="emerald" />
              <StatCard icon={<Layers className="w-4 h-4" />} label="Đoạn vector (chunks)" value={stats.totalChunks} hint={stats.chunksNeedingReindex > 0 ? `${stats.chunksNeedingReindex} cần lập chỉ mục lại` : 'Chỉ mục đồng bộ'} color="purple" />
              <StatCard icon={<MessageSquare className="w-4 h-4" />} label="Câu hỏi đã hỏi" value={stats.totalQuestions} hint={`${stats.totalConversations} cuộc hội thoại`} color="amber" />
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              {/* Uploads last 7 days */}
              <div className="p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
                <h3 className="text-xs font-semibold text-slate-200 mb-4">Tài liệu tải lên 7 ngày gần nhất</h3>
                {stats.uploadsLast7Days.every((d) => d.count === 0) ? (
                  <div className="h-36 flex flex-col items-center justify-center text-center gap-1">
                    <p className="text-xs text-slate-400">Không có tài liệu nào được tải lên trong 7 ngày qua.</p>
                    <p className="text-[11px] text-slate-500">Tổng cộng hiện có {stats.totalDocuments} tài liệu trong hệ thống.</p>
                  </div>
                ) : (
                <div className="flex items-end gap-2 h-36">
                  {stats.uploadsLast7Days.map((d) => (
                    <div key={d.date} className="flex-1 flex flex-col items-center gap-1.5 h-full justify-end">
                      <span className="text-[11px] text-slate-300 font-mono">{d.count}</span>
                      <div
                        className={`w-full rounded-t-md ${d.count > 0 ? 'bg-indigo-500' : 'bg-slate-800'} min-h-[3px]`}
                        style={{ height: `${(d.count / maxUpload) * 100}%` }}
                        title={`${d.date}: ${d.count} tài liệu`}
                      />
                      <span className="text-[11px] text-slate-500">{d.date.slice(8, 10)}/{d.date.slice(5, 7)}</span>
                    </div>
                  ))}
                </div>
                )}
              </div>

              {/* Documents by type */}
              <div className="p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
                <h3 className="text-xs font-semibold text-slate-200 mb-4">Phân bố định dạng tài liệu</h3>
                {Object.keys(stats.documentsByType).length === 0 ? (
                  <p className="text-xs text-slate-500">Chưa có tài liệu nào trong hệ thống.</p>
                ) : (
                  <div className="space-y-2.5">
                    {Object.entries(stats.documentsByType).map(([type, count]) => (
                      <div key={type} className="flex items-center gap-3 text-xs">
                        <span className="w-12 font-mono text-slate-300">{type}</span>
                        <div className="flex-1 h-2.5 rounded-full bg-slate-800 overflow-hidden">
                          <div className="h-full rounded-full bg-emerald-500" style={{ width: `${(count / maxType) * 100}%` }} />
                        </div>
                        <span className="w-8 text-right font-mono text-slate-400">{count}</span>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              {/* AI status */}
              <div className="p-4 rounded-2xl bg-slate-950/70 border border-slate-800 space-y-2 text-xs">
                <div className="flex items-center justify-between">
                  <h3 className="font-semibold text-slate-200 flex items-center gap-2">
                    <Cpu className="w-4 h-4 text-indigo-400" /> Trạng thái AI
                  </h3>
                  <span
                    className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border whitespace-nowrap ${
                      stats.ai.geminiConfigured
                        ? 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30'
                        : 'bg-amber-500/10 text-amber-400 border-amber-500/30'
                    }`}
                  >
                    {stats.ai.geminiConfigured ? 'GEMINI ĐANG HOẠT ĐỘNG' : 'OFFLINE (CHƯA CÓ API KEY)'}
                  </span>
                </div>
                <InfoRow label="Model sinh câu trả lời" value={stats.ai.model} />
                <InfoRow label="Mức suy luận (thinking)" value={stats.ai.thinkingLevel} />
                <InfoRow label="Model embedding" value={stats.ai.embeddingModel} />
                <InfoRow label="Top-K ngữ cảnh mặc định" value={String(stats.ai.topK)} />
                <InfoRow label="API Key" value={stats.ai.apiKeyMasked || '(chưa cấu hình)'} />
              </div>

              {/* Vector index health */}
              <div className="p-4 rounded-2xl bg-slate-950/70 border border-slate-800 space-y-3 text-xs">
                <h3 className="font-semibold text-slate-200 flex items-center gap-2">
                  <HardDrive className="w-4 h-4 text-purple-400" /> Sức khỏe chỉ mục vector
                </h3>
                <div className="space-y-1.5">
                  {Object.entries(stats.embeddingDimensions).map(([dim, count]) => (
                    <InfoRow key={dim} label={dim === '0' ? 'Thiếu vector' : `Vector ${dim} chiều`} value={`${count} đoạn`} />
                  ))}
                  {Object.keys(stats.embeddingDimensions).length === 0 && <p className="text-slate-500">Chưa có dữ liệu vector.</p>}
                </div>
                {stats.chunksNeedingReindex > 0 ? (
                  <div className="p-2.5 rounded-lg bg-amber-500/10 border border-amber-500/30 text-amber-300 flex items-start gap-2">
                    <AlertTriangle className="w-4 h-4 flex-shrink-0 mt-0.5" />
                    <span>
                      {stats.chunksNeedingReindex} đoạn có vector lệch chiều (thường do lỗi Gemini lúc tải lên). Các đoạn này vẫn tìm được bằng từ khóa
                      nhưng kém chính xác hơn — hãy lập chỉ mục lại.
                    </span>
                  </div>
                ) : (
                  <div className="p-2.5 rounded-lg bg-emerald-500/10 border border-emerald-500/30 text-emerald-300 flex items-center gap-2">
                    <CheckCircle2 className="w-4 h-4" />
                    <span>Toàn bộ vector đồng bộ với model embedding hiện tại.</span>
                  </div>
                )}
                <button
                  onClick={handleReindex}
                  disabled={isReindexing}
                  className="px-3 py-1.5 rounded-lg bg-purple-600/20 hover:bg-purple-600/30 border border-purple-500/30 text-purple-200 font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {isReindexing ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  <span>{isReindexing ? 'Đang lập chỉ mục lại...' : 'Lập chỉ mục lại vector lỗi'}</span>
                </button>
              </div>
            </div>
          </div>
        )}

        {/* ============== USERS ============== */}
        {tab === 'users' && (
          <div className="max-w-6xl mx-auto space-y-3">
            <SearchBox value={userQuery} onChange={setUserQuery} placeholder="Tìm theo tên đăng nhập, họ tên, email..." />
            <div className="rounded-2xl border border-slate-800 overflow-x-auto bg-slate-950/60">
              <table className="w-full min-w-[760px] text-xs">
                <thead className="bg-slate-900/80 text-slate-400 text-[11px] uppercase tracking-wider whitespace-nowrap">
                  <tr>
                    <th className="text-left px-4 py-2.5 font-semibold">Người dùng</th>
                    <th className="text-left px-3 py-2.5 font-semibold">Vai trò</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Tài liệu</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Chunks</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Hội thoại</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Dung lượng</th>
                    <th className="text-left px-3 py-2.5 font-semibold">Hoạt động gần nhất</th>
                    <th className="text-right px-4 py-2.5 font-semibold">Thao tác</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {filteredUsers.map((u) => {
                    const isSelf = u.id === currentUser.id;
                    const isBusy = busyId === u.id;
                    return (
                      <tr key={u.id} className="hover:bg-slate-900/50">
                        <td className="px-4 py-2.5">
                          <div className="font-semibold text-slate-200">
                            {u.fullName} {isSelf && <span className="text-[11px] text-amber-400 font-normal">(bạn)</span>}
                          </div>
                          <div className="text-[11px] text-slate-500 font-mono">
                            @{u.username}
                            {u.email ? ` • ${u.email}` : ''}
                          </div>
                        </td>
                        <td className="px-3 py-2.5">
                          <span
                            className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border whitespace-nowrap ${
                              u.role === 'ROLE_ADMIN'
                                ? 'bg-amber-500/10 text-amber-300 border-amber-500/30'
                                : 'bg-slate-800 text-slate-300 border-slate-700'
                            }`}
                          >
                            {u.role === 'ROLE_ADMIN' ? 'Quản trị viên' : 'Người dùng'}
                          </span>
                        </td>
                        <td className="px-3 py-2.5 text-right font-mono text-slate-300">{u.documentCount}</td>
                        <td className="px-3 py-2.5 text-right font-mono text-slate-300">{u.chunkCount}</td>
                        <td className="px-3 py-2.5 text-right font-mono text-slate-300">{u.conversationCount}</td>
                        <td className="px-3 py-2.5 text-right font-mono text-slate-400">{formatBytes(u.storageBytes)}</td>
                        <td className="px-3 py-2.5 text-slate-400">{formatDate(u.lastActiveAt)}</td>
                        <td className="px-4 py-2.5">
                          <div className="flex items-center justify-end gap-1">
                            {isBusy ? (
                              <Loader2 className="w-4 h-4 animate-spin text-slate-400" />
                            ) : (
                              <>
                                <IconButton
                                  title={u.role === 'ROLE_ADMIN' ? 'Thu hồi quyền quản trị' : 'Cấp quyền quản trị'}
                                  disabled={isSelf}
                                  onClick={() => handleToggleRole(u)}
                                  className="hover:text-amber-300 hover:bg-amber-500/10"
                                >
                                  <UserCog className="w-3.5 h-3.5" />
                                </IconButton>
                                <IconButton
                                  title="Đặt lại mật khẩu"
                                  onClick={() => {
                                    setNewPassword('');
                                    setPasswordTarget(u);
                                  }}
                                  className="hover:text-indigo-300 hover:bg-indigo-500/10"
                                >
                                  <KeyRound className="w-3.5 h-3.5" />
                                </IconButton>
                                <IconButton
                                  title={isSelf ? 'Không thể tự xóa tài khoản đang đăng nhập' : 'Xóa người dùng'}
                                  disabled={isSelf}
                                  onClick={() => handleDeleteUser(u)}
                                  className="hover:text-rose-400 hover:bg-rose-500/10"
                                >
                                  <Trash2 className="w-3.5 h-3.5" />
                                </IconButton>
                              </>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                  {filteredUsers.length === 0 && (
                    <tr>
                      <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                        Không tìm thấy người dùng phù hợp.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* ============== DOCUMENTS ============== */}
        {tab === 'documents' && (
          <div className="max-w-6xl mx-auto space-y-3">
            <SearchBox value={docQuery} onChange={setDocQuery} placeholder="Tìm theo tên file, người sở hữu, định dạng..." />
            <p className="text-[11px] text-slate-500 px-1">
              Quản trị viên chỉ xem thông tin mô tả (metadata) và có thể xóa tài liệu; nội dung tài liệu vẫn được cách ly cho chủ sở hữu.
            </p>
            <div className="rounded-2xl border border-slate-800 overflow-x-auto bg-slate-950/60">
              <table className="w-full min-w-[760px] text-xs">
                <thead className="bg-slate-900/80 text-slate-400 text-[11px] uppercase tracking-wider whitespace-nowrap">
                  <tr>
                    <th className="text-left px-4 py-2.5 font-semibold">Tài liệu</th>
                    <th className="text-left px-3 py-2.5 font-semibold">Chủ sở hữu</th>
                    <th className="text-left px-3 py-2.5 font-semibold">Định dạng</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Trang</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Chunks</th>
                    <th className="text-right px-3 py-2.5 font-semibold">Dung lượng</th>
                    <th className="text-left px-3 py-2.5 font-semibold">Tải lên</th>
                    <th className="text-right px-4 py-2.5 font-semibold">Xóa</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {filteredDocs.map((d) => (
                    <tr key={d.id} className="hover:bg-slate-900/50 align-top">
                      <td className="px-4 py-2.5 max-w-sm">
                        <div className="font-semibold text-slate-200 truncate" title={d.filename}>
                          {d.filename}
                        </div>
                      </td>
                      <td className="px-3 py-2.5">
                        <div className="text-slate-300">{d.ownerFullName || '—'}</div>
                        <div className="text-[11px] text-slate-500 font-mono">@{d.ownerUsername}</div>
                      </td>
                      <td className="px-3 py-2.5">
                        <span className="px-1.5 py-0.5 rounded bg-slate-800 text-slate-300 font-mono text-[11px]">{d.fileType || '?'}</span>
                      </td>
                      <td className="px-3 py-2.5 text-right font-mono text-slate-300">{d.pageCount}</td>
                      <td className="px-3 py-2.5 text-right font-mono text-slate-300">{d.chunkCount}</td>
                      <td className="px-3 py-2.5 text-right font-mono text-slate-400">{formatBytes(d.fileSize)}</td>
                      <td className="px-3 py-2.5 text-slate-400 whitespace-nowrap">{formatDate(d.uploadDate)}</td>
                      <td className="px-4 py-2.5 text-right">
                        {busyId === d.id ? (
                          <Loader2 className="w-4 h-4 animate-spin text-slate-400 inline" />
                        ) : (
                          <IconButton title="Xóa tài liệu" onClick={() => handleDeleteDocument(d)} className="hover:text-rose-400 hover:bg-rose-500/10">
                            <Trash2 className="w-3.5 h-3.5" />
                          </IconButton>
                        )}
                      </td>
                    </tr>
                  ))}
                  {filteredDocs.length === 0 && (
                    <tr>
                      <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                        {documents.length === 0 ? 'Hệ thống chưa có tài liệu nào.' : 'Không tìm thấy tài liệu phù hợp.'}
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* ============== AI CONFIG ============== */}
        {tab === 'ai' && stats && (
          <div className="max-w-3xl mx-auto space-y-4">
            <div className="p-5 rounded-2xl bg-slate-950/70 border border-slate-800 space-y-4">
              <h3 className="text-sm font-semibold text-white flex items-center gap-2">
                <Cpu className="w-4 h-4 text-indigo-400" /> Model trả lời & mức suy luận
              </h3>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
                <label className="space-y-1.5">
                  <span className="text-slate-400">Model Gemini</span>
                  <input
                    list="admin-model-presets"
                    value={model}
                    onChange={(e) => setModel(e.target.value)}
                    className="w-full px-3 py-2 rounded-lg bg-slate-900 border border-slate-700 text-slate-100 focus:outline-none focus:border-indigo-500 font-mono"
                  />
                  <datalist id="admin-model-presets">
                    {MODEL_PRESETS.map((m) => (
                      <option key={m} value={m} />
                    ))}
                  </datalist>
                </label>
                <label className="space-y-1.5">
                  <span className="text-slate-400">Mức suy luận (thinking level)</span>
                  <select
                    value={thinkingLevel}
                    onChange={(e) => setThinkingLevel(e.target.value)}
                    className="w-full px-3 py-2 rounded-lg bg-slate-900 border border-slate-700 text-slate-100 focus:outline-none focus:border-indigo-500"
                  >
                    {THINKING_LEVELS.map((l) => (
                      <option key={l} value={l}>
                        {l}
                      </option>
                    ))}
                  </select>
                </label>
              </div>
              <p className="text-[11px] text-slate-500">
                Mức HIGH cho câu trả lời kỹ nhất nhưng chậm hơn; LOW/MINIMAL phản hồi nhanh. Nếu model chính quá tải, hệ thống tự chuyển sang model dự phòng
                và tạm bỏ qua model lỗi trong vài phút để người dùng không phải chờ lại.
              </p>
              {stats.ai.coolingDownModels && Object.keys(stats.ai.coolingDownModels).length > 0 && (
                <div className="p-3 rounded-xl border border-amber-500/30 bg-amber-500/10 text-amber-200 text-[11px] space-y-1">
                  <div className="font-semibold flex items-center gap-1.5">
                    <AlertTriangle className="w-3.5 h-3.5" /> Model đang tạm bỏ qua do quá tải / không phản hồi
                  </div>
                  {Object.entries(stats.ai.coolingDownModels).map(([name, seconds]) => (
                    <div key={name} className="font-mono">
                      {name} <span className="opacity-70">— thử lại sau khoảng {Math.max(1, Math.ceil(seconds / 60))} phút</span>
                    </div>
                  ))}
                </div>
              )}
              <button
                onClick={handleSaveModel}
                disabled={isSavingModel || !model.trim()}
                className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold flex items-center gap-1.5 disabled:opacity-50"
              >
                {isSavingModel ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Save className="w-3.5 h-3.5" />}
                <span>Lưu cấu hình model</span>
              </button>
            </div>

            <div className="p-5 rounded-2xl bg-slate-950/70 border border-slate-800 space-y-4">
              <h3 className="text-sm font-semibold text-white flex items-center gap-2">
                <KeyRound className="w-4 h-4 text-amber-400" /> Google Gemini API Key
              </h3>
              <div className="text-xs text-slate-400">
                Key hiện tại: <span className="font-mono text-slate-200">{stats.ai.apiKeyMasked || '(chưa cấu hình)'}</span>
              </div>
              <input
                type="password"
                value={apiKey}
                onChange={(e) => setApiKey(e.target.value)}
                placeholder="Dán API Key mới để thay thế key hiện tại"
                autoComplete="off"
                className="w-full px-3 py-2 rounded-lg bg-slate-900 border border-slate-700 text-slate-100 text-xs focus:outline-none focus:border-amber-500 font-mono"
              />
              <p className="text-[11px] text-slate-500">
                Key được lưu ở máy chủ trong <span className="font-mono">backend/data/runtime-config.json</span> (đã được .gitignore bỏ qua) và có hiệu lực ngay, không cần khởi động lại.
              </p>
              <div className="flex items-center gap-2">
                <button
                  onClick={handleSaveKey}
                  disabled={isSavingKey || !apiKey.trim()}
                  className="px-4 py-2 rounded-xl bg-amber-500 hover:bg-amber-400 text-slate-950 text-xs font-semibold flex items-center gap-1.5 disabled:opacity-50"
                >
                  {isSavingKey ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Save className="w-3.5 h-3.5" />}
                  <span>Lưu API Key</span>
                </button>
                <button
                  onClick={handleTest}
                  disabled={isTesting}
                  className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {isTesting ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Zap className="w-3.5 h-3.5" />}
                  <span>{isTesting ? 'Đang kiểm tra...' : 'Kiểm tra kết nối'}</span>
                </button>
                {stats.ai.geminiConfigured && (
                  <button
                    onClick={handleClearKey}
                    disabled={isSavingKey}
                    className="ml-auto px-3 py-2 rounded-xl text-rose-300 hover:bg-rose-500/10 text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    <span>Xóa API Key</span>
                  </button>
                )}
              </div>
              {testResult && (
                <div
                  className={`p-3 rounded-xl border text-xs flex items-start gap-2 ${
                    !testResult.ok
                      ? 'bg-rose-500/10 border-rose-500/30 text-rose-300'
                      : testResult.degraded
                        ? 'bg-amber-500/10 border-amber-500/30 text-amber-200'
                        : 'bg-emerald-500/10 border-emerald-500/30 text-emerald-300'
                  }`}
                >
                  {testResult.ok && !testResult.degraded ? <CheckCircle2 className="w-4 h-4 flex-shrink-0" /> : <AlertTriangle className="w-4 h-4 flex-shrink-0" />}
                  <div className="break-words">
                    <div className="font-semibold">{testResult.message}</div>
                    <div className="opacity-80 mt-0.5">
                      Model chính: <span className="font-mono">{testResult.model}</span>
                      {testResult.modelUsed && testResult.modelUsed !== testResult.model && (
                        <> · Đang trả lời bằng: <span className="font-mono">{testResult.modelUsed}</span></>
                      )}
                    </div>
                  </div>
                </div>
              )}
            </div>
          </div>
        )}
      </div>

      {/* Confirm dialog */}
      {confirm && (
        <Modal title={confirm.title} onClose={() => setConfirm(null)}>
          <p className="text-xs text-slate-300 leading-relaxed">{confirm.message}</p>
          <div className="flex justify-end gap-2 pt-2">
            <button onClick={() => setConfirm(null)} className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs">
              Hủy
            </button>
            <button
              onClick={async () => {
                const action = confirm.action;
                setConfirm(null);
                await action();
              }}
              className="px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-xs font-semibold"
            >
              Xác nhận
            </button>
          </div>
        </Modal>
      )}

      {/* Reset password dialog */}
      {passwordTarget && (
        <Modal title={`Đặt lại mật khẩu cho @${passwordTarget.username}`} onClose={() => setPasswordTarget(null)}>
          <input
            type="password"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && handleResetPassword()}
            placeholder="Mật khẩu mới (tối thiểu 6 ký tự)"
            autoComplete="new-password"
            autoFocus
            className="w-full px-3 py-2 rounded-lg bg-slate-950 border border-slate-700 text-slate-100 text-xs focus:outline-none focus:border-indigo-500"
          />
          <div className="flex justify-end gap-2 pt-2">
            <button onClick={() => setPasswordTarget(null)} className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs">
              Hủy
            </button>
            <button
              onClick={handleResetPassword}
              disabled={newPassword.length < 6}
              className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold disabled:opacity-50"
            >
              Đặt lại mật khẩu
            </button>
          </div>
        </Modal>
      )}
    </div>
  );
};

const COLOR_CLASSES: Record<string, string> = {
  indigo: 'text-indigo-400 bg-indigo-500/10 border-indigo-500/30',
  emerald: 'text-emerald-400 bg-emerald-500/10 border-emerald-500/30',
  purple: 'text-purple-400 bg-purple-500/10 border-purple-500/30',
  amber: 'text-amber-400 bg-amber-500/10 border-amber-500/30',
};

const StatCard: React.FC<{ icon: React.ReactNode; label: string; value: number; hint?: string; color: string }> = ({ icon, label, value, hint, color }) => (
  <div className="p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
    <div className="flex items-center gap-2 mb-2">
      <div className={`w-7 h-7 rounded-lg border flex items-center justify-center ${COLOR_CLASSES[color]}`}>{icon}</div>
      <span className="text-[11px] text-slate-400">{label}</span>
    </div>
    <div className="text-2xl font-bold text-white font-mono">{value.toLocaleString('vi-VN')}</div>
    {hint && <div className="text-[11px] text-slate-500 mt-0.5">{hint}</div>}
  </div>
);

const InfoRow: React.FC<{ label: string; value: string }> = ({ label, value }) => (
  <div className="flex items-center justify-between gap-3">
    <span className="text-slate-400">{label}</span>
    <span className="font-mono text-slate-200 truncate">{value}</span>
  </div>
);

const SearchBox: React.FC<{ value: string; onChange: (v: string) => void; placeholder: string }> = ({ value, onChange, placeholder }) => (
  <div className="relative">
    <Search className="w-3.5 h-3.5 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2" />
    <input
      value={value}
      onChange={(e) => onChange(e.target.value)}
      placeholder={placeholder}
      className="w-full pl-9 pr-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-amber-500/60"
    />
  </div>
);

const IconButton: React.FC<{
  title: string;
  onClick: () => void;
  disabled?: boolean;
  className?: string;
  children: React.ReactNode;
}> = ({ title, onClick, disabled, className, children }) => (
  <button
    type="button"
    title={title}
    onClick={onClick}
    disabled={disabled}
    className={`p-1.5 rounded-lg text-slate-400 transition-colors disabled:opacity-30 disabled:pointer-events-none ${className || ''}`}
  >
    {children}
  </button>
);

const Modal: React.FC<{ title: string; onClose: () => void; children: React.ReactNode }> = ({ title, onClose, children }) => {
  useEscapeKey(onClose);
  return (
  <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70" {...backdropDismiss(onClose)}>
    <div role="dialog" aria-modal="true" aria-label={title} className="bg-slate-900 border border-slate-800 rounded-2xl w-full max-w-md shadow-2xl">
      <div className="px-5 py-3.5 border-b border-slate-800 flex items-center justify-between">
        <h3 className="text-sm font-semibold text-white">{title}</h3>
        <button onClick={onClose} className="p-1 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800">
          <X className="w-4 h-4" />
        </button>
      </div>
      <div className="p-5 space-y-3">{children}</div>
    </div>
  </div>
  );
};
