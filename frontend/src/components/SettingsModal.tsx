import React, { useState } from 'react';
import { useEscapeKey, backdropDismiss } from '../useDismiss';
import {
  X,
  Server,
  AlertCircle,
  CheckCircle2,
  Loader2,
  Zap,
  Sparkles,
  Database
} from 'lucide-react';
import type { SystemStatus, GeminiTestResult } from '../types';
import { api } from '../api';

interface SettingsModalProps {
  systemStatus: SystemStatus | null;
  onClose: () => void;
  onRefreshStatus: () => void;
}

export const SettingsModal: React.FC<SettingsModalProps> = ({
  systemStatus,
  onClose,
  onRefreshStatus,
}) => {
  useEscapeKey(onClose);
  const [error, setError] = useState<string | null>(null);
  const [isTesting, setIsTesting] = useState(false);
  const [testResult, setTestResult] = useState<GeminiTestResult | null>(null);

  const handleTestConnection = async () => {
    setIsTesting(true);
    setTestResult(null);
    setError(null);
    try {
      onRefreshStatus();
      const res = await api.testGeminiConnection();
      setTestResult(res);
    } catch (err: any) {
      setError(err.message || 'Không thể kiểm tra kết nối Gemini.');
    } finally {
      setIsTesting(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 animate-fade-in" {...backdropDismiss(onClose)}>
      <div role="dialog" aria-modal="true" className="bg-slate-900 border border-slate-800 rounded-2xl w-full max-w-lg flex flex-col shadow-2xl overflow-hidden">
        {/* Header */}
        <div className="p-5 border-b border-slate-800 flex items-center justify-between bg-slate-950/60">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-xl bg-indigo-500/10 border border-indigo-500/20 flex items-center justify-center">
              <Server className="w-5 h-5 text-indigo-400" />
            </div>
            <div>
              <h2 className="font-bold text-white text-base">Thông tin hệ thống & AI</h2>
              <p className="text-xs text-slate-400">Trạng thái Google Gemini AI và máy chủ Spring Boot</p>
            </div>
          </div>

          <button
            onClick={onClose}
            className="p-2 rounded-xl text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Content */}
        <div className="p-6 space-y-4 bg-slate-900">
          {error && (
            <div className="p-3.5 rounded-xl bg-rose-500/10 border border-rose-500/30 flex items-center gap-2.5 text-rose-300 text-xs">
              <AlertCircle className="w-4 h-4 flex-shrink-0" />
              <span>{error}</span>
            </div>
          )}

          {/* AI Engine Info */}
          <div className="p-4 rounded-xl bg-slate-950 border border-slate-800/80 space-y-2.5">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-xs font-semibold text-slate-200">
                <Sparkles className="w-4 h-4 text-indigo-400" />
                <span>Trợ lý AI xử lý tài liệu</span>
              </div>
              <span className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border ${systemStatus?.geminiConfigured ? 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30' : 'bg-amber-500/10 text-amber-400 border-amber-500/30'}`}>
                {systemStatus?.geminiConfigured ? 'ĐANG HOẠT ĐỘNG' : 'OFFLINE'}
              </span>
            </div>
            <p className="text-[11px] text-slate-400 leading-relaxed">
              {systemStatus?.geminiConfigured
                ? 'Hệ thống AI đã sẵn sàng cho tìm kiếm ngữ nghĩa, OCR tài liệu scan, tóm tắt và hỏi đáp kèm trích dẫn nguồn.'
                : 'Chưa cấu hình Google Gemini API Key: hệ thống chỉ trích xuất các đoạn liên quan, chưa tổng hợp câu trả lời bằng AI. Quản trị viên có thể nhập API Key trong trang Quản Trị Hệ Thống.'}
            </p>
            {systemStatus?.model && (
              <div className="grid grid-cols-2 gap-2 text-[11px] text-slate-400 pt-1">
                <div>Model: <span className="font-mono text-slate-200">{systemStatus.model}</span></div>
                <div>Suy luận: <span className="font-mono text-slate-200">{systemStatus.thinkingLevel || '—'}</span></div>
              </div>
            )}
          </div>

          {/* Backend & Vector Store Info */}
          <div className="p-4 rounded-xl bg-slate-950 border border-slate-800/80 space-y-2">
            <div className="flex items-center gap-2 text-xs font-semibold text-slate-200">
              <Database className="w-4 h-4 text-emerald-400" />
              <span>Máy chủ Spring Boot & Kho tri thức</span>
            </div>
            <div className="grid grid-cols-2 gap-2 text-[11px] text-slate-400 pt-1">
              <div>
                Trạng thái: <span className="text-emerald-400 font-medium">{systemStatus?.status || 'ONLINE'}</span>
              </div>
              <div>
                Swagger UI:{' '}
                <a
                  href="http://localhost:8080/swagger-ui.html"
                  target="_blank"
                  rel="noreferrer"
                  className="text-indigo-400 hover:underline"
                >
                  /swagger-ui.html
                </a>
              </div>
              <div>
                Tài liệu cá nhân: <span className="font-mono text-slate-200">{systemStatus?.totalDocuments ?? 0}</span>
              </div>
              <div>
                Vector Chunks: <span className="font-mono text-slate-200">{systemStatus?.totalChunks ?? 0}</span>
              </div>
            </div>
          </div>

          {testResult && (
            <div
              className={`p-3.5 rounded-xl border flex items-start gap-2.5 text-xs ${
                testResult.ok
                  ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-300'
                  : 'bg-rose-500/10 border-rose-500/30 text-rose-300'
              }`}
            >
              {testResult.ok ? (
                <CheckCircle2 className="w-4 h-4 flex-shrink-0 mt-0.5" />
              ) : (
                <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
              )}
              <div className="space-y-0.5">
                <div className="font-semibold">{testResult.message}</div>
                {testResult.reply && (
                  <div className="text-[11px] opacity-80">Phản hồi kiểm tra: "{testResult.reply}"</div>
                )}
              </div>
            </div>
          )}

          {/* Actions */}
          <div className="pt-2 flex items-center justify-between gap-2">
            <button
              type="button"
              onClick={handleTestConnection}
              disabled={isTesting}
              className="px-3.5 py-2 rounded-xl bg-indigo-600/20 hover:bg-indigo-600/30 border border-indigo-500/30 text-indigo-300 text-xs font-medium transition-colors flex items-center gap-1.5 disabled:opacity-50"
            >
              {isTesting ? (
                <Loader2 className="w-3.5 h-3.5 animate-spin" />
              ) : (
                <Zap className="w-3.5 h-3.5" />
              )}
              <span>{isTesting ? 'Đang kiểm tra...' : 'Kiểm tra kết nối Gemini'}</span>
            </button>

            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors"
            >
              Đóng
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
