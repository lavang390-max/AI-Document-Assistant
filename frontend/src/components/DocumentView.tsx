import React, { useState, useRef, useEffect } from 'react';
import { useEscapeKey, backdropDismiss } from '../useDismiss';
import { pageUnitOf } from '../pageUnit';
import {
  Upload,
  FileText,
  Trash2,
  Eye,
  MessageSquare,
  FileSpreadsheet,
  AlertCircle,
  CheckCircle2,
  HardDrive,
  Loader2,
  Search,
  X
} from 'lucide-react';
import type { DocumentMetadata } from '../types';

interface DocumentViewProps {
  documents: DocumentMetadata[];
  onUpload: (file: File) => Promise<void>;
  onDelete: (id: string) => Promise<void>;
  onSelectForChat: (id: string) => void;
  onViewChunks: (id: string, name: string) => void;
}

type FormatFilter = 'ALL' | 'PDF' | 'DOCX' | 'PPTX' | 'TABLE' | 'TEXT';

export const DocumentView: React.FC<DocumentViewProps> = ({
  documents,
  onUpload,
  onDelete,
  onSelectForChat,
  onViewChunks,
}) => {
  const [isDragging, setIsDragging] = useState(false);
  const [isUploading, setIsUploading] = useState(false);
  const [uploadStep, setUploadStep] = useState<1 | 2 | 3>(1);
  const [uploadingFileName, setUploadingFileName] = useState('');
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [confirmDeleteDoc, setConfirmDeleteDoc] = useState<DocumentMetadata | null>(null);
  useEscapeKey(() => setConfirmDeleteDoc(null), !!confirmDeleteDoc);
  const [uploadError, setUploadError] = useState<string | null>(null);
  const [uploadSuccess, setUploadSuccess] = useState<string | null>(null);
  const [searchQuery, setSearchQuery] = useState('');
  const [formatFilter, setFormatFilter] = useState<FormatFilter>('ALL');
  const fileInputRef = useRef<HTMLInputElement>(null);

  const MAX_FILE_SIZE_BYTES = 50 * 1024 * 1024;

  useEffect(() => {
    if (!isUploading) {
      setUploadStep(1);
      return;
    }
    const t1 = setTimeout(() => setUploadStep(2), 700);
    const t2 = setTimeout(() => setUploadStep(3), 1800);
    return () => {
      clearTimeout(t1);
      clearTimeout(t2);
    };
  }, [isUploading]);

  const handleDragOver = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(true);
  };

  const handleDragLeave = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(false);
  };

  const handleDrop = async (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(false);
    const files = e.dataTransfer.files;
    if (files.length > 0 && !isUploading) {
      handleFile(files[0]);
    }
  };

  const handleFile = async (file: File) => {
    setUploadError(null);
    setUploadSuccess(null);

    if (file.size === 0) {
      setUploadError('File tải lên đang rỗng (0 bytes).');
      return;
    }
    if (file.size > MAX_FILE_SIZE_BYTES) {
      setUploadError('Dung lượng file vượt quá giới hạn 50MB.');
      return;
    }

    setUploadingFileName(file.name);
    setUploadStep(1);
    setIsUploading(true);

    try {
      await onUpload(file);
      setUploadSuccess(`Đã phân tích và lập chỉ mục thành công tài liệu "${file.name}".`);
      setTimeout(() => setUploadSuccess(null), 5000);
    } catch (err: any) {
      setUploadError(err.message || 'Lỗi trong quá trình upload và lập chỉ mục.');
    } finally {
      setIsUploading(false);
      setUploadingFileName('');
      if (fileInputRef.current) {
        fileInputRef.current.value = '';
      }
    }
  };

  const handleConfirmDelete = async () => {
    if (!confirmDeleteDoc || deletingId) return;
    const targetId = confirmDeleteDoc.id;
    setDeletingId(targetId);
    try {
      await onDelete(targetId);
      setConfirmDeleteDoc(null);
    } catch (err: any) {
      setUploadError(err.message || 'Không thể xóa tài liệu.');
    } finally {
      setDeletingId(null);
    }
  };

  const formatFileSize = (bytes: number) => {
    if (bytes === 0) return '0 B';
    const k = 1024;
    const sizes = ['B', 'KB', 'MB', 'GB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
  };

  const getFormatBadge = (fileType: string) => {
    switch (fileType?.toUpperCase()) {
      case 'PDF':
        return {
          icon: <FileText className="w-5 h-5 text-rose-400" />,
          bg: 'bg-rose-500/10 text-rose-400 border-rose-500/30',
        };
      case 'DOCX':
      case 'DOC':
        return {
          icon: <FileText className="w-5 h-5 text-blue-400" />,
          bg: 'bg-blue-500/10 text-blue-400 border-blue-500/30',
        };
      case 'PPTX':
      case 'PPT':
        return {
          icon: <FileText className="w-5 h-5 text-amber-400" />,
          bg: 'bg-amber-500/10 text-amber-400 border-amber-500/30',
        };
      case 'XLSX':
      case 'XLS':
      case 'CSV':
        return {
          icon: <FileSpreadsheet className="w-5 h-5 text-emerald-400" />,
          bg: 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30',
        };
      default:
        return {
          icon: <FileText className="w-5 h-5 text-slate-400" />,
          bg: 'bg-slate-500/10 text-slate-400 border-slate-500/30',
        };
    }
  };

  const filteredDocuments = documents.filter((doc) => {
    const matchesSearch =
      !searchQuery.trim() ||
      doc.filename.toLowerCase().includes(searchQuery.trim().toLowerCase());
    if (!matchesSearch) return false;

    const ft = doc.fileType?.toUpperCase() || '';
    if (formatFilter === 'PDF') return ft === 'PDF';
    if (formatFilter === 'DOCX') return ft === 'DOCX' || ft === 'DOC';
    if (formatFilter === 'PPTX') return ft === 'PPTX' || ft === 'PPT';
    if (formatFilter === 'TABLE') return ft === 'XLSX' || ft === 'XLS' || ft === 'CSV';
    if (formatFilter === 'TEXT') return ft === 'TXT' || ft === 'MD' || ft === 'MARKDOWN';
    return true;
  });

  const uploadSteps = [
    { step: 1, label: 'Tải tệp lên máy chủ' },
    { step: 2, label: 'Bóc tách nội dung & chia đoạn' },
    { step: 3, label: 'Tạo Vector Embeddings AI' },
  ] as const;

  return (
    <div className="flex-1 flex flex-col h-full min-h-0 min-w-0 bg-slate-900/50 overflow-y-auto">
      {/* Header */}
      <div className="px-4 md:px-8 py-4 md:py-6 border-b border-slate-800/80 bg-slate-950/40">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 sm:gap-4">
          <div>
            <h1 className="text-lg md:text-xl font-bold text-white tracking-tight flex items-center gap-2">
              <HardDrive className="w-5 h-5 text-indigo-400" />
              <span>Tài liệu cá nhân</span>
            </h1>
            <p className="text-xs text-slate-400 mt-1">
              Mỗi tài liệu tải lên được chia đoạn và lập chỉ mục để dùng khi hỏi đáp.
            </p>
          </div>
          <button
            onClick={() => fileInputRef.current?.click()}
            disabled={isUploading}
            className="flex items-center gap-2 px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white font-medium text-xs transition-all disabled:opacity-50 flex-shrink-0"
          >
            {isUploading ? (
              <>
                <Loader2 className="w-4 h-4 animate-spin" />
                <span>Đang xử lý...</span>
              </>
            ) : (
              <>
                <Upload className="w-4 h-4" />
                <span>Tải lên tài liệu mới</span>
              </>
            )}
          </button>
          <input
            ref={fileInputRef}
            type="file"
            className="hidden"
            accept=".pdf,.docx,.pptx,.xlsx,.csv,.txt,.md"
            onChange={(e) => e.target.files?.[0] && handleFile(e.target.files[0])}
          />
        </div>
      </div>

      <div className="p-4 md:p-8 max-w-6xl mx-auto w-full space-y-6">
        {/* Alerts */}
        {uploadError && (
          <div className="p-4 rounded-xl bg-rose-500/10 border border-rose-500/30 flex items-center justify-between gap-3 text-rose-300 text-xs">
            <div className="flex items-center gap-2.5">
              <AlertCircle className="w-4 h-4 flex-shrink-0" />
              <span>{uploadError}</span>
            </div>
            <button onClick={() => setUploadError(null)} className="text-rose-400 hover:text-rose-200">
              <X className="w-4 h-4" />
            </button>
          </div>
        )}

        {uploadSuccess && (
          <div className="p-4 rounded-xl bg-emerald-500/10 border border-emerald-500/30 flex items-center justify-between gap-3 text-emerald-300 text-xs">
            <div className="flex items-center gap-2.5">
              <CheckCircle2 className="w-4 h-4 flex-shrink-0" />
              <span>{uploadSuccess}</span>
            </div>
            <button onClick={() => setUploadSuccess(null)} className="text-emerald-400 hover:text-emerald-200">
              <X className="w-4 h-4" />
            </button>
          </div>
        )}

        {/* Drag and Drop Box / Step Progress */}
        <div
          onDragOver={handleDragOver}
          onDragLeave={handleDragLeave}
          onDrop={handleDrop}
          onClick={() => !isUploading && fileInputRef.current?.click()}
          className={`border-2 border-dashed rounded-2xl p-5 md:p-8 text-center transition-all ${
            isUploading
              ? 'border-indigo-500/60 bg-indigo-950/20 cursor-wait'
              : isDragging
              ? 'border-indigo-500 bg-indigo-500/10 scale-[1.01] cursor-pointer'
              : 'border-slate-700/80 bg-slate-800/20 hover:border-slate-600 hover:bg-slate-800/40 cursor-pointer'
          }`}
        >
          <div className="w-14 h-14 rounded-2xl bg-indigo-500/10 border border-indigo-500/20 flex items-center justify-center mx-auto mb-4">
            {isUploading ? (
              <Loader2 className="w-7 h-7 text-indigo-400 animate-spin" />
            ) : (
              <Upload className="w-7 h-7 text-indigo-400" />
            )}
          </div>

          {isUploading ? (
            <div className="max-w-xl mx-auto space-y-4">
              <div>
                <h3 className="text-base font-semibold text-white">
                  Đang xử lý "{uploadingFileName}"
                </h3>
                <p className="text-xs text-slate-400 mt-1">
                  Vui lòng giữ nguyên trang trong giây lát để hệ thống hoàn tất lập chỉ mục.
                </p>
              </div>
              <div className="grid grid-cols-3 gap-2.5 text-left">
                {uploadSteps.map((s) => {
                  const done = uploadStep > s.step;
                  const active = uploadStep === s.step;
                  return (
                    <div
                      key={s.step}
                      className={`p-3 rounded-xl border text-xs flex items-center gap-2 transition-all ${
                        done
                          ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-300'
                          : active
                          ? 'bg-indigo-500/15 border-indigo-500/40 text-indigo-200'
                          : 'bg-slate-900/60 border-slate-800 text-slate-500'
                      }`}
                    >
                      {done ? (
                        <CheckCircle2 className="w-4 h-4 text-emerald-400 flex-shrink-0" />
                      ) : active ? (
                        <Loader2 className="w-4 h-4 text-indigo-400 animate-spin flex-shrink-0" />
                      ) : (
                        <span className="w-4 h-4 rounded-full border border-slate-700 text-[11px] flex items-center justify-center flex-shrink-0">
                          {s.step}
                        </span>
                      )}
                      <span className="font-medium leading-tight">{s.label}</span>
                    </div>
                  );
                })}
              </div>
            </div>
          ) : (
            <>
              <h3 className="text-base font-semibold text-white mb-1">
                Kéo thả tài liệu vào đây hoặc nhấn để chọn file
              </h3>
              <p className="text-xs text-slate-400 max-w-md mx-auto mb-3">
                Định dạng: <span className="text-slate-200 font-medium">PDF, Word (.docx), PowerPoint (.pptx), Excel (.xlsx), CSV, TXT</span> (Dung lượng tối đa 50MB).
              </p>

              <p className="text-[11px] text-slate-500">PDF dạng ảnh scan sẽ được nhận dạng chữ (OCR) tự động.</p>
            </>
          )}
        </div>

        {/* Document List */}
        <div>
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 mb-4">
            <h2 className="text-sm font-semibold text-slate-300 uppercase tracking-wider">
              Danh sách tài liệu đã đánh chỉ mục ({documents.length})
            </h2>

            {documents.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                <div className="relative">
                  <Search className="w-3.5 h-3.5 text-slate-500 absolute left-3 top-2.5" />
                  <input
                    type="text"
                    value={searchQuery}
                    onChange={(e) => setSearchQuery(e.target.value)}
                    placeholder="Tìm tên tài liệu..."
                    className="pl-8 pr-3 py-1.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-200 placeholder-slate-500 focus:outline-none focus:border-indigo-500 w-48"
                  />
                </div>
                <div className="flex items-center gap-1 bg-slate-950 border border-slate-800 rounded-xl p-1 text-[11px]">
                  {(
                    [
                      { id: 'ALL', label: 'Tất cả' },
                      { id: 'PDF', label: 'PDF' },
                      { id: 'DOCX', label: 'Word' },
                      { id: 'PPTX', label: 'Slide' },
                      { id: 'TABLE', label: 'Bảng' },
                      { id: 'TEXT', label: 'Text' },
                    ] as { id: FormatFilter; label: string }[]
                  ).map((f) => (
                    <button
                      key={f.id}
                      onClick={() => setFormatFilter(f.id)}
                      className={`px-2 py-1 rounded-lg transition-colors ${
                        formatFilter === f.id
                          ? 'bg-indigo-600 text-white font-medium'
                          : 'text-slate-400 hover:text-slate-200'
                      }`}
                    >
                      {f.label}
                    </button>
                  ))}
                </div>
              </div>
            )}
          </div>

          {documents.length === 0 ? (
            <div className="p-12 text-center rounded-2xl border border-slate-800 bg-slate-900/40 text-slate-500">
              <FileText className="w-10 h-10 mx-auto mb-3 opacity-40" />
              <p className="text-sm text-slate-300 font-medium">Chưa có tài liệu nào trong kho của bạn.</p>
              <p className="text-xs text-slate-500 mt-1">
                Hãy tải lên tài liệu đầu tiên (PDF, Word, PowerPoint, Excel, CSV hoặc TXT) để bắt đầu hỏi đáp cùng AI.
              </p>
            </div>
          ) : filteredDocuments.length === 0 ? (
            <div className="p-10 text-center rounded-2xl border border-slate-800 bg-slate-900/40 text-slate-500 text-xs">
              Không tìm thấy tài liệu nào khớp với bộ lọc hiện tại.
            </div>
          ) : (
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {filteredDocuments.map((doc) => {
                const badge = getFormatBadge(doc.fileType);
                return (
                  <div
                    key={doc.id}
                    className="p-5 rounded-2xl bg-slate-800/40 border border-slate-800 hover:border-slate-700/80 transition-all flex flex-col justify-between group shadow-sm hover:shadow-md hover:bg-slate-800/60"
                  >
                    <div>
                      {/* Card Header */}
                      <div className="flex items-start justify-between gap-3 mb-3">
                        <div className="flex items-center gap-3 truncate">
                          <div className={`p-2.5 rounded-xl border ${badge.bg}`}>
                            {badge.icon}
                          </div>
                          <div className="truncate">
                            <h3 className="font-semibold text-sm text-slate-200 truncate" title={doc.filename}>
                              {doc.filename}
                            </h3>
                            <div className="flex items-center gap-2 text-xs text-slate-400 mt-0.5">
                              <span className="uppercase font-mono text-[11px] px-1.5 py-0.2 rounded bg-slate-800 border border-slate-700">
                                {doc.fileType}
                              </span>
                              <span>•</span>
                              <span>{formatFileSize(doc.fileSize)}</span>
                            </div>
                          </div>
                        </div>

                        <button
                          onClick={() => setConfirmDeleteDoc(doc)}
                          disabled={deletingId === doc.id}
                          className="p-1.5 rounded-lg text-slate-500 hover:text-rose-400 hover:bg-rose-500/10 transition-colors disabled:opacity-40"
                          title="Xóa tài liệu"
                        >
                          {deletingId === doc.id ? (
                            <Loader2 className="w-4 h-4 animate-spin text-rose-400" />
                          ) : (
                            <Trash2 className="w-4 h-4" />
                          )}
                        </button>
                      </div>

                      {/* Stats */}
                      <div className="grid grid-cols-2 gap-2 my-3 p-2.5 rounded-xl bg-slate-900/60 border border-slate-800/80 text-xs">
                        <div>
                          <div className="text-[11px] text-slate-500">Số đoạn (Chunks)</div>
                          <div className="font-semibold text-indigo-400 font-mono">
                            {doc.chunkCount} đoạn
                          </div>
                        </div>
                        <div>
                          <div className="text-[11px] text-slate-500">{pageUnitOf(doc.fileType).title}</div>
                          <div className="font-semibold text-slate-300 font-mono">
                            {doc.pageCount} {pageUnitOf(doc.fileType).unit}
                          </div>
                        </div>
                      </div>

                      {doc.summary && (
                        <div className="mb-3 bg-slate-900/40 p-2.5 rounded-xl border border-slate-800/60">
                          {/* line-clamp đặt ở phần tử không có padding để dòng thứ 4 không bị lộ nửa chữ */}
                          <p className="text-xs text-slate-400 leading-relaxed line-clamp-3 select-text" title={doc.summary}>
                            {doc.summary}
                          </p>
                        </div>
                      )}
                    </div>

                    {/* Card Footer Actions */}
                    <div className="flex items-center gap-2 pt-3 border-t border-slate-800/80">
                      <button
                        onClick={() => onViewChunks(doc.id, doc.filename)}
                        className="flex-1 flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 border border-slate-700/60 text-xs text-slate-300 transition-colors"
                      >
                        <Eye className="w-3.5 h-3.5" />
                        <span>Xem các Chunks</span>
                      </button>

                      <button
                        onClick={() => onSelectForChat(doc.id)}
                        className="flex-1 flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-indigo-600/80 hover:bg-indigo-600 text-xs text-white font-medium transition-colors shadow-sm"
                      >
                        <MessageSquare className="w-3.5 h-3.5" />
                        <span>Hỏi đáp tài liệu này</span>
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>

      {/* Delete Confirmation Modal */}
      {confirmDeleteDoc && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 animate-fade-in"
          {...backdropDismiss(() => setConfirmDeleteDoc(null))}
        >
          <div role="dialog" aria-modal="true" className="bg-slate-900 border border-slate-800 rounded-2xl w-full max-w-md p-6 shadow-2xl space-y-4">
            <div className="flex items-start gap-3">
              <div className="w-10 h-10 rounded-xl bg-rose-500/10 border border-rose-500/30 flex items-center justify-center text-rose-400 flex-shrink-0">
                <Trash2 className="w-5 h-5" />
              </div>
              <div>
                <h3 className="text-base font-bold text-white">Xác nhận xóa tài liệu</h3>
                <p className="text-xs text-slate-400 mt-1 leading-relaxed">
                  Bạn có chắc muốn xóa <span className="text-slate-200 font-semibold">"{confirmDeleteDoc.filename}"</span>? Toàn bộ {confirmDeleteDoc.chunkCount} đoạn văn bản và vector embeddings liên quan sẽ bị xóa vĩnh viễn.
                </p>
              </div>
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                disabled={Boolean(deletingId)}
                onClick={() => setConfirmDeleteDoc(null)}
                className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs font-medium transition-colors"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={Boolean(deletingId)}
                onClick={handleConfirmDelete}
                className="px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-xs font-semibold transition-colors flex items-center gap-1.5 disabled:opacity-50"
              >
                {deletingId ? (
                  <>
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    <span>Đang xóa...</span>
                  </>
                ) : (
                  <span>Xóa vĩnh viễn</span>
                )}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
