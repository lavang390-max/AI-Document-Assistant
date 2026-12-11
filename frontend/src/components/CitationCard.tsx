import React, { useState } from 'react';
import { BookOpen, ChevronDown, ChevronUp, FileText } from 'lucide-react';
import type { Citation } from '../types';
import { pageUnitOf } from '../pageUnit';

/** Dưới ngưỡng này đoạn được đưa vào để bao quát toàn tài liệu (tóm tắt...), không phải do khớp câu hỏi. */
const COVERAGE_SCORE_THRESHOLD = 0.05;

interface CitationCardProps {
  citation: Citation;
}

export const CitationCard: React.FC<CitationCardProps> = ({ citation }) => {
  const [isExpanded, setIsExpanded] = useState(false);

  return (
    <div className="rounded-xl border border-slate-700/60 bg-slate-800/40 hover:bg-slate-800/70 transition-all text-xs overflow-hidden">
      <button
        onClick={() => setIsExpanded(!isExpanded)}
        className="w-full px-3 py-2 flex items-center justify-between text-left gap-2"
      >
        <div className="flex items-center gap-2 truncate">
          <span className="w-5 h-5 rounded-full bg-indigo-500/20 text-indigo-300 border border-indigo-500/30 font-bold flex items-center justify-center text-[11px] flex-shrink-0">
            {citation.citationNumber}
          </span>
          <FileText className="w-3.5 h-3.5 text-slate-400 flex-shrink-0" />
          <span className="font-medium text-slate-200 truncate" title={citation.documentName}>
            {citation.documentName}
          </span>
          <span className="text-[11px] text-indigo-400 bg-indigo-950/80 px-1.5 py-0.5 rounded border border-indigo-800/50 flex-shrink-0">
            {pageUnitOf(citation.documentName).label} {citation.pageNumber}
          </span>
        </div>

        <div className="flex items-center gap-2 flex-shrink-0">
          {citation.score >= COVERAGE_SCORE_THRESHOLD ? (
            <span className="text-[11px] text-slate-400 font-mono" title="Độ liên quan với câu hỏi">
              Khớp {(citation.score * 100).toFixed(0)}%
            </span>
          ) : (
            <span
              className="text-[11px] text-slate-400"
              title="Đoạn được lấy thêm để bao quát toàn bộ tài liệu (dùng cho tóm tắt, so sánh...)"
            >
              Ngữ cảnh tổng quan
            </span>
          )}
          {isExpanded ? (
            <ChevronUp className="w-3.5 h-3.5 text-slate-400" />
          ) : (
            <ChevronDown className="w-3.5 h-3.5 text-slate-400" />
          )}
        </div>
      </button>

      {isExpanded && (
        <div className="px-3 pb-3 pt-1 border-t border-slate-700/40 bg-slate-900/50">
          <p className="text-slate-300 text-xs italic leading-relaxed whitespace-pre-wrap">
            "{citation.snippet}"
          </p>
          <div className="mt-2 text-[11px] text-slate-500">
            Đoạn #{citation.chunkIndex} trong tài liệu
          </div>
        </div>
      )}
    </div>
  );
};
