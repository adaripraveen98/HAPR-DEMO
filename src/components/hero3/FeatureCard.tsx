import React from 'react';

export interface FeatureCardProps {
  id: string;
  stepNumber: string;
  title: string;
  description: string;
  isActive?: boolean;
  isCompleted?: boolean;
  onClick?: () => void;
}

export const FeatureCard: React.FC<FeatureCardProps> = ({
  id,
  stepNumber,
  title,
  description,
  isActive = false,
  isCompleted = false,
  onClick,
}) => {
  return (
    <div
      id={id}
      onClick={onClick}
      className={`relative rounded-2xl p-5 lg:p-6 transition-all duration-300 cursor-pointer border backdrop-blur-md ${
        isActive
          ? 'border-[#f4058d] bg-[#0f040a]/80 shadow-[0_0_25px_rgba(244,5,141,0.35)] scale-[1.01]'
          : isCompleted
          ? 'border-[#f4058d]/50 bg-black/50'
          : 'border-white/10 bg-black/40 hover:border-white/20 hover:bg-black/60 shadow-lg'
      }`}
    >
      {/* Step Number in hot pink */}
      <div className="text-[#f4058d] font-bold text-base sm:text-lg mb-2 flex items-center justify-between">
        <span>{stepNumber}</span>
        {isActive && (
          <span className="inline-flex items-center gap-1.5 text-[10px] uppercase font-semibold text-[#f4058d] bg-[#f4058d]/10 px-2 py-0.5 rounded-full border border-[#f4058d]/30">
            <span className="w-1.5 h-1.5 rounded-full bg-[#f4058d] animate-ping" />
            Active
          </span>
        )}
        {isCompleted && !isActive && (
          <span className="text-[10px] uppercase font-semibold text-emerald-400 bg-emerald-950/40 px-2 py-0.5 rounded-full border border-emerald-800/40">
            ✓ Done
          </span>
        )}
      </div>

      {/* Card Title */}
      <h3 className="text-white text-xs sm:text-[13px] font-bold uppercase tracking-wider mb-2">
        {title}
      </h3>

      {/* Card Description */}
      <p className="text-neutral-400 text-xs sm:text-[13px] leading-relaxed select-none">
        {description}
      </p>
    </div>
  );
};

