import React from 'react';
import { X, Code2, BookOpen, Layers } from 'lucide-react';

interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title: string;
  description: string;
}

export const InteractiveModal: React.FC<ModalProps> = ({
  isOpen,
  onClose,
  title,
  description,
}) => {
  if (!isOpen) return null;

  return (
    <div
      id="interactive-modal-overlay"
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/85 backdrop-blur-md animate-in fade-in duration-200"
      onClick={onClose}
    >
      <div
        id="interactive-modal-content"
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-lg bg-[#0a0a0f] border border-white/10 rounded-2xl p-6 shadow-2xl relative"
      >
        <button
          id="btn-close-modal"
          onClick={onClose}
          className="absolute top-4 right-4 text-neutral-400 hover:text-white p-1 rounded-lg hover:bg-white/10 transition-colors"
        >
          <X className="w-5 h-5" />
        </button>

        <div className="flex items-center gap-3 mb-4">
          <div className="w-10 h-10 rounded-xl bg-[#f4058d]/10 border border-[#f4058d]/30 flex items-center justify-center text-[#f4058d]">
            {title.includes('GitHub') ? (
              <Code2 className="w-5 h-5" />
            ) : title.includes('Doc') ? (
              <BookOpen className="w-5 h-5" />
            ) : (
              <Layers className="w-5 h-5" />
            )}
          </div>
          <div>
            <h3 className="text-white text-lg font-bold">{title}</h3>
            <span className="text-xs text-[#f4058d] font-mono">HAPR Automated Engine</span>
          </div>
        </div>

        <p className="text-neutral-300 text-sm leading-relaxed mb-6">
          {description}
        </p>

        <div className="bg-black/60 rounded-xl p-4 border border-neutral-800/80 mb-6 font-mono text-xs text-neutral-400 space-y-2">
          <div className="flex items-center justify-between text-neutral-300">
            <span>Benchmark:</span>
            <span className="text-[#f4058d]">Defects4J / QuixBugs</span>
          </div>
          <div className="flex items-center justify-between text-neutral-300">
            <span>Adaptive Engine:</span>
            <span className="text-emerald-400">Online Controller v2.4</span>
          </div>
          <div className="flex items-center justify-between text-neutral-300">
            <span>Search Budget:</span>
            <span>120 iterations / test</span>
          </div>
        </div>

        <div className="flex justify-end gap-3">
          <button
            onClick={onClose}
            className="px-4 py-2 text-xs font-semibold uppercase tracking-wider text-neutral-400 hover:text-white rounded-lg border border-neutral-800 hover:border-neutral-700 transition-all cursor-pointer"
          >
            Close
          </button>
          <button
            onClick={onClose}
            className="px-5 py-2 text-xs font-bold uppercase tracking-wider bg-[#f4058d] hover:bg-[#e00480] text-white rounded-lg transition-all shadow-[0_0_15px_rgba(244,5,141,0.4)] cursor-pointer"
          >
            Continue
          </button>
        </div>
      </div>
    </div>
  );
};

