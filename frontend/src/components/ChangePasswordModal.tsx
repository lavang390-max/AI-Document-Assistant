import React, { useState } from 'react';
import { useEscapeKey } from '../useDismiss';
import { KeyRound, Loader2, ShieldAlert, X } from 'lucide-react';
import { api } from '../api';

interface ChangePasswordModalProps {
  /** Bắt buộc đổi (tài khoản quản trị còn dùng mật khẩu mặc định): ẩn nút đóng, chỉ cho "Để sau" kèm cảnh báo */
  required?: boolean;
  onClose: () => void;
  onChanged: () => void;
}

export const ChangePasswordModal: React.FC<ChangePasswordModalProps> = ({ required, onClose, onChanged }) => {
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  // Esc = "Hủy"/"Để sau"; không cho bấm ra ngoài để đóng nhầm khi đang nhập mật khẩu
  useEscapeKey(onClose, !isSaving);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (newPassword.length < 6) {
      setError('Mật khẩu mới tối thiểu 6 ký tự.');
      return;
    }
    if (newPassword !== confirmPassword) {
      setError('Mật khẩu nhập lại không khớp.');
      return;
    }
    setIsSaving(true);
    try {
      await api.changePassword(currentPassword, newPassword);
      onChanged();
    } catch (err: any) {
      setError(err.message || 'Không thể đổi mật khẩu.');
    } finally {
      setIsSaving(false);
    }
  };

  const inputClass =
    'w-full px-3 py-2 rounded-lg bg-slate-900 border border-slate-700 text-slate-100 text-xs focus:outline-none focus:border-indigo-500';

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4">
      <form
        onSubmit={handleSubmit}
        className="w-full max-w-sm rounded-2xl bg-slate-950 border border-slate-800 shadow-2xl p-5 space-y-4"
      >
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-white flex items-center gap-2">
            <KeyRound className="w-4 h-4 text-indigo-400" /> Đổi mật khẩu
          </h3>
          {!required && (
            <button type="button" onClick={onClose} className="p-1 text-slate-400 hover:text-white rounded-lg">
              <X className="w-4 h-4" />
            </button>
          )}
        </div>

        {required && (
          <div className="p-3 rounded-xl border border-amber-500/30 bg-amber-500/10 text-amber-200 text-[11px] flex gap-2">
            <ShieldAlert className="w-4 h-4 flex-shrink-0" />
            <span>
              Tài khoản quản trị đang dùng <b>mật khẩu mặc định</b> (công khai trong tài liệu hướng dẫn). Hãy đổi ngay để
              tránh người khác chiếm quyền quản trị.
            </span>
          </div>
        )}

        <label className="block space-y-1.5 text-xs">
          <span className="text-slate-400">Mật khẩu hiện tại</span>
          <input
            type="password"
            value={currentPassword}
            onChange={(e) => setCurrentPassword(e.target.value)}
            autoComplete="current-password"
            className={inputClass}
            required
          />
        </label>
        <label className="block space-y-1.5 text-xs">
          <span className="text-slate-400">Mật khẩu mới (tối thiểu 6 ký tự)</span>
          <input
            type="password"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            autoComplete="new-password"
            className={inputClass}
            required
          />
        </label>
        <label className="block space-y-1.5 text-xs">
          <span className="text-slate-400">Nhập lại mật khẩu mới</span>
          <input
            type="password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            autoComplete="new-password"
            className={inputClass}
            required
          />
        </label>

        {error && <div className="text-[11px] text-rose-300">{error}</div>}

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs"
          >
            {required ? 'Để sau' : 'Hủy'}
          </button>
          <button
            type="submit"
            disabled={isSaving}
            className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold flex items-center gap-1.5 disabled:opacity-50"
          >
            {isSaving && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
            <span>Đổi mật khẩu</span>
          </button>
        </div>
      </form>
    </div>
  );
};
