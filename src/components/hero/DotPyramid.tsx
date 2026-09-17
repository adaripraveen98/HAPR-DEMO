import React from 'react';

interface DotPyramidProps {
  className?: string;
  isActive?: boolean;
}

export const DotPyramid: React.FC<DotPyramidProps> = ({ className = '', isActive = false }) => {
  // 5 rows: 1, 3, 5, 7, 9 dots
  const rows = [1, 3, 5, 7, 9];

  return (
    <div className={`inline-flex flex-col items-center gap-[3px] ${className}`} id="hapr-dot-pyramid">
      {rows.map((count, rowIndex) => (
        <div key={rowIndex} className="flex items-center gap-[3px]">
          {Array.from({ length: count }).map((_, dotIndex) => (
            <span
              key={dotIndex}
              className={`w-[3px] h-[3px] rounded-full bg-[#f4058d] transition-all duration-300 ${
                isActive ? 'animate-pulse shadow-[0_0_6px_#f4058d]' : ''
              }`}
              style={{
                boxShadow: isActive ? '0 0 4px #f4058d' : 'none',
                animationDelay: `${(rowIndex * 3 + dotIndex) * 40}ms`,
              }}
            />
          ))}
        </div>
      ))}
    </div>
  );
};

