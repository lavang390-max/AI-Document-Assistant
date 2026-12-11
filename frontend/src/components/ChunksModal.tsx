import React, { useState, useEffect } from 'react';
import { useEscapeKey, backdropDismiss } from '../useDismiss';
import { pageUnitOf } from '../pageUnit';
import { X, Layers, Search, FileText, Loader2 } from 'lucide-react';
import type { DocumentChunk } from '../types';
import { api } from '../api';

interface ChunksModalProps {
  documentId: string;
  documentName: string;
  onClose: () => void;
}

export const ChunksModal: React.FC<ChunksModalProps> = ({
  documentId,
  documentName,
  onClose,
}) => {
  const [chunks, setChunks] = useState<DocumentChunk[]>([]);
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');

  useEscapeKey(onClose);

  useEffect(() => {
    setLoading(true);
    api.getDocumentChunks(documentId)
      .then((data) => setChunks(data))
      .catch((err) => console.error(err))
      .finally(() => setLoading(false));
  }, [documentId]);

  const filteredChunks = chunks.filter((c) =>
    c.content.toLowerCase().includes(search.toLowerCase())
  );

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 animate-fade-in" {...backdropDismiss(onClose)}>
      <div role="dialog" aria-modal="true" className="bg-slate-900 border border-slate-800 rounded-2xl w-full max-w-4xl max-h-[85vh] flex flex-col shadow-2xl overflow-hidden">
        {/* Modal Header */}
        <div className="p-5 border-b border-slate-800 flex items-center justify-between bg-slate-950/60">
          <div className="flex items-center gap-3 truncate">
            <div className="w-10 h-10 rounded-xl bg-indigo-500/10 border border-indigo-500/20 flex items-center justify-center flex-shrink-0">
              <Layers className="w-5 h-5 text-indigo-400" />
            </div>
            <div className="truncate">
              <h2 className="font-bold text-white text-base truncate" title={documentName}>
                Chi tiết phân đoạn: {documentName}
              </h2>
              <p className="text-xs text-slate-400">
                Tổng cộng {chunks.length} đoạn ngữ cảnh đã được bóc tách và tạo vector embedding
              </p>
            </div>
          </div>

          <button
            onClick={onClose}
            className="p-2 rounded-xl text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Filter Input */}
        <div className="p-4 border-b border-slate-800 bg-slate-900/80">
          <div className="relative">
            <Search className="w-4 h-4 text-slate-500 absolute left-3.5 top-3" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Tìm kiếm nội dung trong các đoạn chunk..."
              className="w-full pl-10 pr-4 py-2 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-200 placeholder-slate-500 focus:outline-none focus:border-indigo-500"
            />
          </div>
        </div>

        {/* Chunks List */}
        <div className="flex-1 overflow-y-auto p-5 space-y-3 bg-slate-950/30">
          {loading ? (
            <div className="h-64 flex flex-col items-center justify-center text-slate-400">
              <Loader2 className="w-8 h-8 text-indigo-400 animate-spin mb-2" />
              <span className="text-xs">Đang tải danh sách các đoạn chunk...</span>
            </div>
          ) : filteredChunks.length === 0 ? (
            <div className="text-center py-12 text-slate-500 text-xs">
              Không tìm thấy đoạn chunk nào phù hợp với từ khóa "{search}".
            </div>
          ) : (
            filteredChunks.map((chunk) => (
              <div
                key={chunk.id}
                className="p-4 rounded-xl bg-slate-900/90 border border-slate-800/80 hover:border-slate-700 transition-all text-xs space-y-2"
              >
                <div className="flex items-center justify-between text-slate-400 text-[11px] pb-1 border-b border-slate-800/60">
                  <div className="flex items-center gap-2">
                    <span className="font-semibold text-indigo-400 bg-indigo-950/80 px-2 py-0.5 rounded border border-indigo-800/60">
                      Đoạn #{chunk.chunkIndex}
                    </span>
                    <span>•</span>
                    <span>{pageUnitOf(documentName).label} {chunk.pageNumber}</span>
                  </div>
                  <span className="font-mono text-slate-500">{chunk.content.length} ký tự</span>
                </div>
                <p className="text-slate-300 leading-relaxed whitespace-pre-wrap font-sans">
                  {chunk.content}
                </p>
              </div>
            ))
          )}
        </div>

        {/* Modal Footer */}
        <div className="p-4 border-t border-slate-800 bg-slate-950/80 flex justify-end">
          <button
            onClick={onClose}
            className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors"
          >
            Đóng
          </button>
        </div>
      </div>
    </div>
  );
};
