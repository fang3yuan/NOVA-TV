import React, { useId } from 'react';

interface NovaLogoProps {
  compact?: boolean;
  className?: string;
  showTvLabel?: boolean;
}

export const NovaLogo: React.FC<NovaLogoProps> = ({
  compact = false,
  className = '',
  showTvLabel = true,
}) => {
  const gradientId = useId();

  if (compact) {
    return (
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 64 64"
        className={className || 'w-8 h-8'}
        aria-label="NOVA TV"
      >
        <defs>
          <linearGradient id={gradientId} x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#FF82C1" />
            <stop offset="60%" stopColor="#FF4FA3" />
            <stop offset="100%" stopColor="#8952E8" />
          </linearGradient>
        </defs>
        <g
          fill="none"
          stroke={`url(#${gradientId})`}
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <path d="M14 46 L17 16 L46 46 L49 16" strokeWidth="4.8" />
          <path d="M35 51 Q47 57 55 46" strokeWidth="3.2" />
        </g>
      </svg>
    );
  }

  return (
    <div className={`inline-flex items-center gap-2 shrink-0 ${className}`}>
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 500 160"
        className="h-9 w-auto"
        aria-label="NOVA"
      >
        <defs>
          <linearGradient id={gradientId} x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#FF82C1" />
            <stop offset="60%" stopColor="#FF4FA3" />
            <stop offset="100%" stopColor="#8952E8" />
          </linearGradient>
        </defs>

        <g
          fill="none"
          stroke={`url(#${gradientId})`}
          strokeWidth="6.4"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          {/* N */}
          <path d="M36 115 L42 42 L102 115 L108 42" />

          {/* O */}
          <path
            d="M155 77
              C155 52 173 40 192 40
              C215 40 229 56 229 78
              C229 102 214 117 192 117
              C169 117 155 100 155 77Z"
          />

          {/* V */}
          <path d="M265 42 L302 115 L341 42" />

          {/* A */}
          <path d="M365 115 L407 42 L449 115 M383 86 L432 86" />

          {/* Signature flourish */}
          <path d="M414 128 Q451 145 479 110" strokeWidth="4.2" />
        </g>
      </svg>
      {showTvLabel && (
        <span className="font-display font-semibold text-sm tracking-wider text-[#D8CAFF]">
          TV
        </span>
      )}
    </div>
  );
};
