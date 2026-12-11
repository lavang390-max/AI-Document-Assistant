import React, { useState, useRef, useEffect } from 'react';
import {
  Send,
  Bot,
  User,
  Plus,
  Copy,
  Check,
  MessageSquareText,
  Layers,
  BookOpen,
  StopCircle,
  FileUp,
  AlignLeft,
  Lightbulb,
  Scale,
  ArrowRight
} from 'lucide-react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import type { ChatMessage, DocumentMetadata, ChatMode, SystemStatus, Citation } from '../types';
import { CitationCard } from './CitationCard';

interface ChatViewProps {
  messages: ChatMessage[];
  onSendMessage: (text: string, mode: ChatMode) => void;
  onClearChat: () => void;
  isLoading: boolean;
  onStopStreaming: () => void;
  documents: DocumentMetadata[];
  selectedDocId: string;
  setSelectedDocId: (id: string) => void;
  currentMode: ChatMode;
  setCurrentMode: (mode: ChatMode) => void;
  systemStatus?: SystemStatus | null;
  onOpenSettings?: () => void;
  onGoToDocs?: () => void;
}

export const ChatView: React.FC<ChatViewProps> = ({
  messages,
  onSendMessage,
  onClearChat,
  isLoading,
  onStopStreaming,
  documents,
  selectedDocId,
  setSelectedDocId,
  currentMode,
  setCurrentMode,
  systemStatus,
  onOpenSettings,
  onGoToDocs,
}) => {
  const [input, setInput] = useState('');
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const textareaRef = useRef<HTMLTextAreaElement>(null);

  const selectedDoc = documents.find((d) => d.id === selectedDocId);

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    scrollToBottom();
  }, [messages]);

  const handleSubmit = (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (!input.trim() || isLoading) return;
    onSendMessage(input.trim(), currentMode);
    setInput('');
    if (textareaRef.current) {
      textareaRef.current.style.height = 'auto';
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSubmit();
    }
  };

  const copyToClipboard = (text: string, id: string) => {
    navigator.clipboard.writeText(text);
    setCopiedId(id);
    setTimeout(() => setCopiedId(null), 2000);
  };

  const modes: { id: ChatMode; label: string; icon: React.ReactNode; desc: string }[] = [
    { id: 'qa', label: 'Hỏi đáp', icon: <MessageSquareText className="w-3.5 h-3.5" />, desc: 'Trả lời trực tiếp từ tài liệu' },
    { id: 'summarize', label: 'Tóm tắt', icon: <AlignLeft className="w-3.5 h-3.5" />, desc: 'Rút gọn các luận điểm cốt lõi' },
    { id: 'explain', label: 'Giải thích', icon: <Lightbulb className="w-3.5 h-3.5" />, desc: 'Phân tích cặn kẽ khái niệm' },
    { id: 'compare', label: 'So sánh', icon: <Scale className="w-3.5 h-3.5" />, desc: 'Đối chiếu phương án & dữ liệu' },
  ];

  const getSampleQuestions = () => {
    if (currentMode === 'summarize') {
      return selectedDoc
        ? [
          `Tóm tắt cô đọng toàn bộ nội dung tài liệu "${selectedDoc.filename}"`,
          `Rút ra 5 kết luận quan trọng nhất trong tài liệu này`,
          `Tóm tắt các số liệu và mốc thời gian đáng chú ý`,
        ]
        : [
          `Tóm tắt tổng quan kho tài liệu hiện tại của tôi`,
          `Tóm lược các chủ đề chính được thảo luận trong các tài liệu`,
        ];
    }
    if (currentMode === 'explain') {
      return selectedDoc
        ? [
          `Giải thích quy trình hoặc phương pháp chính được nêu trong tài liệu "${selectedDoc.filename}"`,
          `Giải thích chi tiết các điều kiện và tiêu chí được đề cập`,
        ]
        : [
          `Giải thích các khái niệm quan trọng nhất xuất hiện trong tài liệu`,
        ];
    }
    if (currentMode === 'compare') {
      return [
        `So sánh các điểm giống và khác nhau giữa các phương án trong tài liệu`,
        `Lập bảng đối chiếu các số liệu hoặc tiêu chuẩn đánh giá`,
      ];
    }
    if (currentMode === 'qa' && selectedDoc?.suggestedQuestions && selectedDoc.suggestedQuestions.length > 0) {
      return selectedDoc.suggestedQuestions;
    }
    return selectedDoc
      ? [
        `Nội dung chính của tài liệu "${selectedDoc.filename}" là gì?`,
        `Tìm các điều kiện hoặc quy định quan trọng nhất trong tài liệu`,
        `Liệt kê các số liệu đáng chú ý trong tài liệu này`,
      ]
      : [
        `Tìm kiếm các thông tin và kết luận quan trọng nhất`,
        `Có những quy định nào áp dụng cho sinh viên trong tài liệu?`,
      ];
  };

  return (
    <div className="flex-1 flex flex-col h-full min-h-0 min-w-0 bg-slate-900/50">
      {/* Top Header */}
      <header className="min-h-14 md:h-16 py-2 border-b border-slate-800/80 px-3 md:px-6 flex flex-wrap items-center justify-between gap-2 bg-slate-950/40 flex-shrink-0">
        <div className="flex items-center gap-3 min-w-0">
          <div className="flex items-center gap-2 px-3 py-1.5 rounded-lg bg-slate-800/80 border border-slate-700/60 text-xs min-w-0">
            <Layers className="w-3.5 h-3.5 text-indigo-400 flex-shrink-0" />
            <span className="text-slate-400 hidden sm:inline">Phạm vi:</span>
            <span
              className="font-semibold text-slate-200 truncate max-w-[45vw] md:max-w-[220px] lg:max-w-xs"
              title={selectedDoc ? selectedDoc.filename : 'Tất cả tài liệu của tôi'}
            >
              {selectedDoc ? selectedDoc.filename : 'Tất cả tài liệu của tôi'}
            </span>
          </div>

          {selectedDoc && (
            <button
              onClick={() => setSelectedDocId('')}
              className="text-[11px] text-slate-400 hover:text-indigo-300 underline flex-shrink-0"
            >
              Hỏi tất cả
            </button>
          )}
        </div>

        {/* Mode Selector Tabs */}
        <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-950 border border-slate-800">
          {modes.map((m) => (
            <button
              key={m.id}
              onClick={() => setCurrentMode(m.id)}
              className={`flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-medium transition-all ${currentMode === m.id
                  ? 'bg-indigo-600 text-white shadow-sm'
                  : 'text-slate-400 hover:text-slate-200 hover:bg-slate-900'
                }`}
              title={m.desc}
              aria-label={m.label}
              aria-pressed={currentMode === m.id}
            >
              {m.icon}
              <span className="hidden sm:inline">{m.label}</span>
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2">
          {messages.length > 0 && (
            <button
              onClick={onClearChat}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-medium text-slate-400 hover:text-indigo-300 hover:bg-indigo-500/10 transition-colors"
              title="Bắt đầu cuộc trò chuyện mới (cuộc trò chuyện hiện tại vẫn được lưu trong lịch sử)"
            >
              <Plus className="w-3.5 h-3.5" />
              <span className="hidden lg:inline">Trò chuyện mới</span>
            </button>
          )}
        </div>
      </header>

      {/* Messages Feed */}
      <div className="flex-1 overflow-y-auto px-3 md:px-6 py-4 md:py-6 space-y-6">
        {messages.length === 0 ? (
          <div className="h-full flex flex-col items-center justify-center max-w-2xl mx-auto text-center px-4">
            <div className="w-16 h-16 rounded-2xl bg-indigo-500/10 border border-indigo-500/20 flex items-center justify-center mb-5 shadow-inner">
              <Bot className="w-8 h-8 text-indigo-400" />
            </div>

            <h2 className="text-xl font-bold text-white mb-2">
              Hỏi đáp tài liệu
            </h2>
            <p className="text-sm text-slate-400 mb-6 max-w-md">
              Câu trả lời chỉ dựa trên tài liệu bạn đã tải lên và ghi rõ nguồn: tên tài liệu, trang hoặc slide.
            </p>

            {documents.length === 0 ? (
              <div className="w-full p-5 rounded-2xl bg-slate-800/40 border border-slate-800 space-y-4 text-left">
                <div className="flex items-start gap-3">
                  <div className="w-10 h-10 rounded-xl bg-indigo-500/15 border border-indigo-500/30 flex items-center justify-center text-indigo-400 flex-shrink-0">
                    <FileUp className="w-5 h-5" />
                  </div>
                  <div>
                    <h3 className="text-sm font-semibold text-white">
                      Chưa có tài liệu nào
                    </h3>
                    <p className="text-xs text-slate-400 mt-1 leading-relaxed">
                      Tải lên ít nhất một tài liệu (PDF, Word, PowerPoint, Excel, CSV hoặc TXT) để bắt đầu đặt câu hỏi.
                    </p>
                  </div>
                </div>
                {onGoToDocs && (
                  <button
                    type="button"
                    onClick={onGoToDocs}
                    className="w-full py-2.5 px-4 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold flex items-center justify-center gap-2 transition-colors"
                  >
                    <FileUp className="w-4 h-4" />
                    <span>Tải tài liệu lên</span>
                    <ArrowRight className="w-4 h-4" />
                  </button>
                )}
              </div>
            ) : (
              /* Quick Suggestions based on active mode */
              <div className="w-full space-y-2 text-left">
                <div className="text-xs font-semibold text-slate-500 uppercase tracking-wider flex items-center gap-1.5 px-1">
                  <span>Gợi ý câu hỏi ({modes.find((m) => m.id === currentMode)?.label}):</span>
                </div>
                <div className="grid grid-cols-1 gap-2">
                  {getSampleQuestions().map((q, idx) => (
                    <button
                      key={idx}
                      onClick={() => onSendMessage(q, currentMode)}
                      className="p-3 rounded-xl bg-slate-800/40 hover:bg-indigo-950/40 border border-slate-800 hover:border-indigo-700/50 text-xs text-slate-300 hover:text-indigo-200 transition-all text-left flex items-center justify-between group"
                    >
                      <span>{q}</span>
                      <Send className="w-3 h-3 text-slate-500 group-hover:text-indigo-400 transition-colors" />
                    </button>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : (
          messages.map((msg) => (
            <div
              key={msg.id}
              className={`flex gap-2 md:gap-4 ${msg.role === 'user' ? 'justify-end' : 'justify-start'}`}
            >
              {msg.role === 'assistant' && (
                <div className="hidden sm:flex w-9 h-9 rounded-xl bg-indigo-600 items-center justify-center flex-shrink-0 shadow-md mt-1">
                  <Bot className="w-5 h-5 text-white" />
                </div>
              )}

              <div className={`max-w-3xl min-w-0 space-y-3 ${msg.role === 'user' ? 'items-end' : 'items-start'}`}>
                {/* Chat Bubble */}
                <div
                  className={`p-4 rounded-2xl text-sm leading-relaxed select-text ${msg.role === 'user'
                      ? 'bg-indigo-600 text-white rounded-tr-sm whitespace-pre-wrap'
                      : 'bg-slate-800/80 text-slate-200 rounded-tl-sm border border-slate-700/60 shadow-md prose-dark'
                    }`}
                >
                  {msg.role === 'user' ? (
                    msg.content
                  ) : msg.isStreaming && !msg.content ? (
                    <div className="flex flex-col gap-1.5 text-xs text-indigo-300">
                      <span>
                        {msg.citations && msg.citations.length > 0
                          ? `Bước 2/2: Đã tìm thấy ${msg.citations.length} nguồn trích dẫn — Gemini AI đang tổng hợp câu trả lời...`
                          : msg.citations
                            ? 'Gemini AI đang soạn câu trả lời...'
                            : 'Bước 1/2: Đang tìm kiếm đoạn văn bản liên quan trong kho tài liệu...'}
                      </span>
                      {msg.statusNote && <span className="text-[11px] text-amber-300/90">⚠️ {msg.statusNote}</span>}
                    </div>
                  ) : (
                    <ReactMarkdown remarkPlugins={[remarkGfm]}>
                      {msg.content}
                    </ReactMarkdown>
                  )}

                  {msg.isStreaming && (
                    <span className="inline-block w-2 h-4 ml-1 bg-indigo-400 animate-pulse align-middle"></span>
                  )}
                </div>

                {/* Citations Section */}
                {msg.citations && msg.citations.length > 0 && (
                  <CitationList
                    citations={msg.citations}
                    answer={msg.content}
                    isStreaming={!!msg.isStreaming}
                  />
                )}

                {/* Footer metadata */}
                {msg.role === 'assistant' && (
                  <div className="flex items-center gap-3 text-xs text-slate-500 px-1">
                    <span>{msg.timestamp}</span>
                    {msg.mode && (
                      <span className="px-1.5 py-0.5 rounded bg-slate-800 text-slate-400 text-[11px]">
                        {modes.find((m) => m.id === msg.mode)?.label ?? msg.mode}
                      </span>
                    )}
                    {msg.modelUsed && !msg.isStreaming && (
                      <span className="text-[11px] font-mono text-slate-500" title="Model đã sinh câu trả lời">
                        {msg.modelUsed}
                      </span>
                    )}
                    <button
                      onClick={() => copyToClipboard(msg.content, msg.id)}
                      className="hover:text-slate-300 flex items-center gap-1 transition-colors"
                      title="Sao chép câu trả lời"
                    >
                      {copiedId === msg.id ? (
                        <>
                          <Check className="w-3 h-3 text-emerald-400" />
                          <span className="text-emerald-400">Đã chép</span>
                        </>
                      ) : (
                        <>
                          <Copy className="w-3 h-3" />
                          <span>Chép</span>
                        </>
                      )}
                    </button>
                  </div>
                )}
              </div>

              {msg.role === 'user' && (
                <div className="w-9 h-9 rounded-xl bg-slate-800 border border-slate-700 flex items-center justify-center flex-shrink-0 mt-1">
                  <User className="w-5 h-5 text-indigo-300" />
                </div>
              )}
            </div>
          ))
        )}
        <div ref={messagesEndRef} />
      </div>

      {/* Input Box */}
      <div className="p-3 md:p-4 border-t border-slate-800/80 bg-slate-950/60 flex-shrink-0">
        <form onSubmit={handleSubmit} className="max-w-4xl mx-auto relative">
          <div className="flex items-end gap-2 bg-slate-900 border border-slate-700/80 rounded-2xl p-2 focus-within:border-indigo-500 focus-within:ring-2 focus-within:ring-indigo-500/20 transition-all shadow-lg">
            <textarea
              ref={textareaRef}
              value={input}
              onChange={(e) => {
                setInput(e.target.value);
                e.target.style.height = 'auto';
                e.target.style.height = Math.min(e.target.scrollHeight, 144) + 'px';
              }}
              onKeyDown={handleKeyDown}
              placeholder={
                currentMode === 'summarize'
                  ? 'Yêu cầu tóm tắt tài liệu...'
                  : currentMode === 'explain'
                    ? 'Nhập nội dung hoặc thuật ngữ cần giải thích...'
                    : currentMode === 'compare'
                      ? 'Nhập nội dung cần so sánh đối chiếu...'
                      : selectedDoc
                        ? `Hỏi về "${selectedDoc.filename}"...`
                        : 'Đặt câu hỏi trên tài liệu của bạn...'
              }
              rows={1}
              className="flex-1 bg-transparent border-0 resize-none px-3 py-2 text-sm text-slate-100 placeholder-slate-500 focus:outline-none max-h-36 min-h-[44px]"
            />

            {isLoading ? (
              <button
                type="button"
                onClick={onStopStreaming}
                className="p-2.5 rounded-xl bg-rose-600 hover:bg-rose-500 text-white transition-all shadow-md flex items-center gap-1.5 text-xs font-medium"
                title="Dừng sinh câu trả lời"
              >
                <StopCircle className="w-4 h-4" />
                <span>Dừng</span>
              </button>
            ) : (
              <button
                type="submit"
                disabled={!input.trim()}
                className="p-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-40 disabled:hover:bg-indigo-600 text-white transition-all flex-shrink-0"
                title="Gửi câu hỏi"
              >
                <Send className="w-4 h-4" />
              </button>
            )}
          </div>

          <div className="mt-2 text-center text-[11px] text-slate-500 flex items-center justify-center gap-2 flex-wrap">
            <span>
              Đang ở chế độ <span className="text-indigo-400 font-semibold">{modes.find(m => m.id === currentMode)?.label}</span>
            </span>
            <span>•</span>
            <button
              type="button"
              onClick={onOpenSettings}
              className="hover:text-indigo-300 transition-colors inline-flex items-center gap-1"
              title="Xem trạng thái hệ thống"
            >
              <span className={`w-1.5 h-1.5 rounded-full ${systemStatus?.geminiConfigured ? 'bg-emerald-400' : 'bg-amber-400'}`}></span>
              <span>
                {systemStatus?.geminiConfigured ? 'Trợ lý AI sẵn sàng' : 'Chế độ Offline'}
              </span>
            </button>
            <span className="hidden sm:inline">•</span>
            <span className="hidden sm:inline">Enter để gửi, Shift+Enter để xuống dòng</span>
          </div>
        </form>
      </div>
    </div>
  );
};

/** Lấy tập số trích dẫn [n] / [1, 2] mà câu trả lời thực sự sử dụng. */
const extractReferencedNumbers = (answer: string): Set<number> => {
  const result = new Set<number>();
  const re = /\[(\d+(?:\s*[,;]\s*\d+)*)\]/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(answer)) !== null) {
    m[1].split(/[,;]/).forEach((n) => {
      const v = parseInt(n.trim(), 10);
      if (!Number.isNaN(v)) result.add(v);
    });
  }
  return result;
};

const CitationList: React.FC<{ citations: Citation[]; answer: string; isStreaming: boolean }> = ({
  citations,
  answer,
  isStreaming,
}) => {
  const [showAll, setShowAll] = useState(false);
  const referenced = isStreaming ? new Set<number>() : extractReferencedNumbers(answer);
  const used = citations.filter((c) => referenced.has(c.citationNumber));
  // Khi câu trả lời có đánh dấu trích dẫn, ưu tiên hiển thị đúng các nguồn được trích; các nguồn còn lại ẩn sau nút "Xem thêm"
  const hasMarkers = used.length > 0;
  const visible = hasMarkers && !showAll ? used : citations;
  const hiddenCount = citations.length - used.length;

  return (
    <div className="space-y-2 pt-1">
      <div className="flex items-center gap-1.5 text-xs text-slate-400 font-medium">
        <BookOpen className="w-3.5 h-3.5 text-indigo-400" />
        <span>
          {hasMarkers
            ? `Nguồn được trích dẫn (${used.length}/${citations.length}):`
            : `Căn cứ nguồn trích xuất (${citations.length}):`}
        </span>
      </div>

      <div className="grid grid-cols-1 gap-2">
        {visible.map((c) => (
          <CitationCard key={c.citationNumber} citation={c} />
        ))}
      </div>

      {hasMarkers && hiddenCount > 0 && (
        <button
          type="button"
          onClick={() => setShowAll((v) => !v)}
          className="text-[11px] text-slate-500 hover:text-indigo-300 transition-colors px-1"
        >
          {showAll ? 'Thu gọn, chỉ hiện nguồn được trích dẫn' : `Xem thêm ${hiddenCount} đoạn tham khảo khác`}
        </button>
      )}
    </div>
  );
};
