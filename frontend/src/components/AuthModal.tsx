import React, { useState } from 'react';
import {
  LogIn,
  UserPlus,
  X,
  Lock,
  User as UserIcon,
  Mail,
  Sparkles,
  AlertCircle,
  Eye,
  EyeOff,
  Bot,
  FileUp,
  Cpu,
  MessageSquareQuote,
  CheckCircle2,
  Loader2,
  ArrowRight
} from 'lucide-react';
import { api } from '../api';
import type { User } from '../types';

interface AuthModalProps {
  mode?: 'page' | 'modal';
  onSuccess: (user: User, action: 'login' | 'register') => void;
  onClose?: () => void;
}

export const AuthModal: React.FC<AuthModalProps> = ({
  mode = 'page',
  onSuccess,
  onClose,
}) => {
  const [tab, setTab] = useState<'login' | 'register'>('login');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');

  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const switchTab = (nextTab: 'login' | 'register') => {
    setTab(nextTab);
    setError(null);
    setPassword('');
    setConfirmPassword('');
    setShowPassword(false);
    setShowConfirmPassword(false);
  };

  const getPasswordStrength = (pwd: string): { label: string; color: string; width: string } => {
    if (!pwd) return { label: '', color: 'bg-slate-800', width: 'w-0' };
    let score = 0;
    if (pwd.length >= 6) score++;
    if (pwd.length >= 10) score++;
    if (/[A-Z]/.test(pwd) && /[a-z]/.test(pwd)) score++;
    if (/[0-9]/.test(pwd)) score++;
    if (/[^A-Za-z0-9]/.test(pwd)) score++;

    if (score <= 2) return { label: 'Yếu', color: 'bg-rose-500', width: 'w-1/3' };
    if (score <= 3) return { label: 'Trung bình', color: 'bg-amber-500', width: 'w-2/3' };
    return { label: 'Mạnh', color: 'bg-emerald-500', width: 'w-full' };
  };

  const validateClient = (): string | null => {
    const cleanUser = username.trim();
    if (!cleanUser) return 'Vui lòng nhập tên đăng nhập.';

    if (tab === 'register') {
      const cleanName = fullName.trim();
      if (cleanName.length < 2) return 'Họ và tên phải có ít nhất 2 ký tự.';
      if (cleanUser.length < 3 || cleanUser.length > 30) {
        return 'Tên đăng nhập phải từ 3 đến 30 ký tự.';
      }
      if (!/^[a-zA-Z0-9._-]+$/.test(cleanUser)) {
        return 'Tên đăng nhập chỉ được chứa chữ cái, số và ký tự . _ -';
      }
      const cleanEmail = email.trim();
      if (cleanEmail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleanEmail)) {
        return 'Địa chỉ email không đúng định dạng.';
      }
      if (password.length < 6) {
        return 'Mật khẩu phải có tối thiểu 6 ký tự.';
      }
      if (password !== confirmPassword) {
        return 'Mật khẩu xác nhận không khớp.';
      }
    } else if (!password) {
      return 'Vui lòng nhập mật khẩu.';
    }

    return null;
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const validationError = validateClient();
    if (validationError) {
      setError(validationError);
      return;
    }

    setError(null);
    setLoading(true);

    try {
      const cleanUser = username.trim();
      if (tab === 'login') {
        const res = await api.login(cleanUser, password);
        onSuccess(res, 'login');
      } else {
        const res = await api.register(
          cleanUser,
          password,
          fullName.trim(),
          email.trim() || undefined
        );
        onSuccess(res, 'register');
      }
    } catch (err: any) {
      setError(err.message || 'Đã xảy ra lỗi xác thực.');
    } finally {
      setLoading(false);
    }
  };

  const strength = getPasswordStrength(password);
  const passwordsMatch = confirmPassword.length > 0 && password === confirmPassword;
  const passwordsMismatch = confirmPassword.length > 0 && password !== confirmPassword;

  const formCard = (
    <div className="bg-slate-900/95 border border-slate-800 rounded-3xl w-full max-w-md flex flex-col shadow-2xl overflow-hidden backdrop-blur-xl">
      {/* Header */}
      <div className="p-6 border-b border-slate-800/80 bg-slate-950/60 flex items-center justify-between">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-2xl bg-gradient-to-tr from-indigo-600 to-purple-600 flex items-center justify-center text-white shadow-lg shadow-indigo-600/25">
            {tab === 'login' ? <LogIn className="w-5 h-5" /> : <UserPlus className="w-5 h-5" />}
          </div>
          <div>
            <h2 className="font-bold text-white text-base">
              {tab === 'login' ? 'Đăng Nhập Tài Khoản' : 'Tạo Tài Khoản Mới'}
            </h2>
            <p className="text-xs text-slate-400">
              {tab === 'login'
                ? 'Truy cập kho tài liệu và lịch sử hỏi đáp của riêng bạn'
                : 'Đăng ký miễn phí để quản lý & hỏi đáp tài liệu bằng AI'}
            </p>
          </div>
        </div>
        {mode === 'modal' && onClose && (
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-xl text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        )}
      </div>

      {/* Tab switch */}
      <div className="px-6 pt-5">
        <div className="grid grid-cols-2 p-1 rounded-xl bg-slate-950 border border-slate-800 text-xs font-semibold">
          <button
            type="button"
            disabled={loading}
            onClick={() => switchTab('login')}
            className={`py-2.5 rounded-lg transition-all flex items-center justify-center gap-1.5 ${
              tab === 'login'
                ? 'bg-indigo-600 text-white shadow-sm'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <LogIn className="w-3.5 h-3.5" />
            <span>Đăng Nhập</span>
          </button>
          <button
            type="button"
            disabled={loading}
            onClick={() => switchTab('register')}
            className={`py-2.5 rounded-lg transition-all flex items-center justify-center gap-1.5 ${
              tab === 'register'
                ? 'bg-indigo-600 text-white shadow-sm'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <UserPlus className="w-3.5 h-3.5" />
            <span>Đăng Ký</span>
          </button>
        </div>
      </div>

      {/* Form */}
      <form onSubmit={handleSubmit} className="p-6 space-y-3.5">
        {error && (
          <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 flex items-start gap-2.5 text-rose-300 text-xs">
            <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
            <span>{error}</span>
          </div>
        )}

        {tab === 'register' && (
          <>
            <div className="space-y-1">
              <label className="text-xs font-medium text-slate-300">
                Họ và tên <span className="text-rose-400">*</span>
              </label>
              <div className="relative">
                <UserIcon className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
                <input
                  type="text"
                  required
                  disabled={loading}
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                  placeholder="Ví dụ: Nguyễn Văn An"
                  className="w-full pl-9 pr-3.5 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500 disabled:opacity-60"
                />
              </div>
            </div>

            <div className="space-y-1">
              <label className="text-xs font-medium text-slate-300">
                Email <span className="text-slate-500 font-normal">(tùy chọn)</span>
              </label>
              <div className="relative">
                <Mail className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
                <input
                  type="email"
                  disabled={loading}
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="email@domain.com"
                  className="w-full pl-9 pr-3.5 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500 disabled:opacity-60"
                />
              </div>
            </div>
          </>
        )}

        <div className="space-y-1">
          <label className="text-xs font-medium text-slate-300">
            Tên đăng nhập <span className="text-rose-400">*</span>
          </label>
          <div className="relative">
            <UserIcon className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
            <input
              type="text"
              required
              disabled={loading}
              autoComplete="username"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder={tab === 'register' ? '3-30 ký tự (chữ, số, . _ -)' : 'Nhập tên đăng nhập'}
              className="w-full pl-9 pr-3.5 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500 font-mono disabled:opacity-60"
            />
          </div>
        </div>

        <div className="space-y-1">
          <label className="text-xs font-medium text-slate-300">
            Mật khẩu <span className="text-rose-400">*</span>
          </label>
          <div className="relative">
            <Lock className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
            <input
              type={showPassword ? 'text' : 'password'}
              required
              disabled={loading}
              autoComplete={tab === 'login' ? 'current-password' : 'new-password'}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={tab === 'register' ? 'Tối thiểu 6 ký tự' : 'Nhập mật khẩu'}
              className="w-full pl-9 pr-10 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500 font-mono disabled:opacity-60"
            />
            <button
              type="button"
              onClick={() => setShowPassword(!showPassword)}
              className="absolute right-3 top-2.5 text-slate-500 hover:text-slate-300 transition-colors"
              tabIndex={-1}
              title={showPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
            >
              {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
            </button>
          </div>

          {tab === 'register' && password.length > 0 && (
            <div className="pt-1 space-y-1">
              <div className="h-1 w-full bg-slate-800 rounded-full overflow-hidden">
                <div className={`h-full ${strength.color} ${strength.width} transition-all duration-300`} />
              </div>
              <div className="flex justify-between text-[10px] text-slate-400">
                <span>Độ mạnh mật khẩu:</span>
                <span className="font-semibold text-slate-200">{strength.label}</span>
              </div>
            </div>
          )}
        </div>

        {tab === 'register' && (
          <div className="space-y-1">
            <label className="text-xs font-medium text-slate-300">
              Xác nhận mật khẩu <span className="text-rose-400">*</span>
            </label>
            <div className="relative">
              <Lock className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
              <input
                type={showConfirmPassword ? 'text' : 'password'}
                required
                disabled={loading}
                autoComplete="new-password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                placeholder="Nhập lại mật khẩu"
                className={`w-full pl-9 pr-10 py-2.5 rounded-xl bg-slate-950 border text-xs text-slate-100 placeholder-slate-500 focus:outline-none font-mono disabled:opacity-60 ${
                  passwordsMismatch
                    ? 'border-rose-500/70 focus:border-rose-500'
                    : passwordsMatch
                    ? 'border-emerald-500/70 focus:border-emerald-500'
                    : 'border-slate-800 focus:border-indigo-500'
                }`}
              />
              <button
                type="button"
                onClick={() => setShowConfirmPassword(!showConfirmPassword)}
                className="absolute right-3 top-2.5 text-slate-500 hover:text-slate-300 transition-colors"
                tabIndex={-1}
                title={showConfirmPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
              >
                {showConfirmPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
              </button>
            </div>
            {passwordsMismatch && (
              <p className="text-[11px] text-rose-400">Mật khẩu nhập lại chưa khớp.</p>
            )}
            {passwordsMatch && (
              <p className="text-[11px] text-emerald-400 flex items-center gap-1">
                <CheckCircle2 className="w-3 h-3" /> Mật khẩu trùng khớp
              </p>
            )}
          </div>
        )}

        <button
          type="submit"
          disabled={loading}
          className="w-full mt-2 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white font-semibold text-xs transition-all shadow-lg shadow-indigo-600/25 disabled:opacity-50 flex items-center justify-center gap-2"
        >
          {loading ? (
            <>
              <Loader2 className="w-4 h-4 animate-spin" />
              <span>{tab === 'login' ? 'Đang xác thực...' : 'Đang tạo tài khoản...'}</span>
            </>
          ) : (
            <>
              <span>{tab === 'login' ? 'Đăng Nhập' : 'Hoàn Tất Đăng Ký'}</span>
              <ArrowRight className="w-4 h-4" />
            </>
          )}
        </button>

        <div className="pt-2 text-center text-xs text-slate-400">
          {tab === 'login' ? (
            <span>
              Chưa có tài khoản?{' '}
              <button
                type="button"
                onClick={() => switchTab('register')}
                className="text-indigo-400 hover:text-indigo-300 font-semibold"
              >
                Đăng ký ngay
              </button>
            </span>
          ) : (
            <span>
              Đã có tài khoản?{' '}
              <button
                type="button"
                onClick={() => switchTab('login')}
                className="text-indigo-400 hover:text-indigo-300 font-semibold"
              >
                Đăng nhập
              </button>
            </span>
          )}
        </div>
      </form>
    </div>
  );

  if (mode === 'modal') {
    return (
      <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fade-in">
        {formCard}
      </div>
    );
  }

  const steps = [
    {
      step: 'Bước 1',
      title: 'Tải lên tài liệu cá nhân',
      desc: 'Hỗ trợ PDF (kể cả trang scan), Word, PowerPoint, Excel, CSV và TXT.',
      icon: <FileUp className="w-4 h-4 text-indigo-400" />,
    },
    {
      step: 'Bước 2',
      title: 'Phân tích & Lập chỉ mục AI',
      desc: 'Tự động chia đoạn ngữ cảnh, tạo vector Gemini Embeddings và tóm tắt nội dung.',
      icon: <Cpu className="w-4 h-4 text-purple-400" />,
    },
    {
      step: 'Bước 3',
      title: 'Hỏi đáp chính xác có trích dẫn',
      desc: 'Trả lời theo ngữ cảnh tài liệu riêng của bạn kèm số trang/slide minh bạch.',
      icon: <MessageSquareQuote className="w-4 h-4 text-emerald-400" />,
    },
  ];

  return (
    <div className="min-h-screen w-screen bg-slate-950 text-slate-100 flex items-center justify-center p-6 relative overflow-y-auto">
      <div className="absolute inset-0 bg-[radial-gradient(circle_at_top_left,rgba(79,70,229,0.16),transparent_45%),radial-gradient(circle_at_bottom_right,rgba(147,51,234,0.12),transparent_45%)] pointer-events-none" />

      <div className="relative z-10 w-full max-w-5xl grid grid-cols-1 lg:grid-cols-12 gap-8 items-center">
        {/* Left Info & Workflow Steps */}
        <div className="lg:col-span-6 space-y-6">
          <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-full bg-indigo-500/10 border border-indigo-500/25 text-indigo-300 text-xs font-medium">
            <Sparkles className="w-3.5 h-3.5" />
            <span>AI Document Assistant • RAG & Google Gemini</span>
          </div>

          <div className="space-y-3">
            <div className="flex items-center gap-3">
              <div className="w-12 h-12 rounded-2xl bg-gradient-to-tr from-indigo-600 via-indigo-500 to-purple-500 flex items-center justify-center shadow-lg shadow-indigo-500/25 ring-1 ring-white/20">
                <Bot className="w-7 h-7 text-white" />
              </div>
              <div>
                <h1 className="text-2xl lg:text-3xl font-bold text-white tracking-tight">
                  Trợ Lý Hỏi Đáp Tài Liệu Thông Minh
                </h1>
                <p className="text-xs text-slate-400">Đồ án cơ sở 4 • Kiến trúc Client – Server (Spring Boot + React)</p>
              </div>
            </div>

            <p className="text-sm text-slate-300 leading-relaxed">
              Không gian làm việc AI bảo mật theo từng tài khoản: tài liệu và lịch sử trao đổi được cách ly hoàn toàn, hỗ trợ tìm kiếm ngữ nghĩa và trích dẫn nguồn chính xác.
            </p>
          </div>

          {/* 3-Step Workflow Guide */}
          <div className="space-y-3 pt-1">
            <div className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              Quy trình thao tác 3 bước
            </div>
            {steps.map((s) => (
              <div
                key={s.step}
                className="p-3.5 rounded-2xl bg-slate-900/70 border border-slate-800/80 flex items-start gap-3.5"
              >
                <div className="w-9 h-9 rounded-xl bg-slate-950 border border-slate-800 flex items-center justify-center flex-shrink-0 mt-0.5">
                  {s.icon}
                </div>
                <div>
                  <div className="flex items-center gap-2">
                    <span className="text-[10px] font-bold uppercase px-1.5 py-0.5 rounded bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
                      {s.step}
                    </span>
                    <h3 className="text-xs font-semibold text-slate-100">{s.title}</h3>
                  </div>
                  <p className="text-xs text-slate-400 mt-1 leading-relaxed">{s.desc}</p>
                </div>
              </div>
            ))}
          </div>
        </div>

        {/* Right Auth Card */}
        <div className="lg:col-span-6 flex justify-center lg:justify-end">
          {formCard}
        </div>
      </div>
    </div>
  );
};
