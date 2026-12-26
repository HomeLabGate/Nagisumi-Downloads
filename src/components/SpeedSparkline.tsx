// SPDX-License-Identifier: GPL-3.0-or-later
// Based on Nagisumi by Pourya FA (https://github.com/PouryaFA81/Nagisumi-v2)

import { formatSpeed } from '../lib/formatters.ts';

interface SpeedSparklineProps {
  samples: number[];
  currentBps: number;
  limitKbps: number;
}

/** Lightweight zero-dependency SVG throughput sparkline. */
export function SpeedSparkline({
  samples,
  currentBps,
  limitKbps,
}: SpeedSparklineProps) {
  const width = 200;
  const height = 44;
  const maxVal = Math.max(1024, ...samples);
  const count = Math.max(2, samples.length);

  const coords = samples.map((val, idx) => {
    const x = (idx / (count - 1)) * width;
    const y = height - 4 - (Math.max(0, val) / maxVal) * (height - 8);
    return `${x.toFixed(1)},${y.toFixed(1)}`;
  });

  const linePoints = coords.join(' ');
  const areaPoints = `0,${height} ${linePoints} ${width},${height}`;

  return (
    <div className="space-y-2">
      <div className="flex items-baseline justify-between gap-2">
        <span className="text-xs text-[#9A9A9E]">Throughput</span>
        <span className="font-mono text-xs font-medium tabular-nums text-[#F2F2F2]">
          {formatSpeed(currentBps)}
        </span>
      </div>

      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="h-11 w-full overflow-visible"
        role="img"
        aria-label={`Live download speed ${formatSpeed(currentBps)}`}
      >
        <defs>
          <linearGradient id="ng-speed-fill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#E7E9EA" stopOpacity="0.22" />
            <stop offset="100%" stopColor="#E7E9EA" stopOpacity="0" />
          </linearGradient>
        </defs>
        <line
          x1="0"
          y1={height - 1}
          x2={width}
          y2={height - 1}
          stroke="rgba(255,255,255,0.08)"
          strokeWidth="1"
        />
        <polygon points={areaPoints} fill="url(#ng-speed-fill)" />
        <polyline
          points={linePoints}
          fill="none"
          stroke="#E7E9EA"
          strokeWidth="1.5"
          strokeLinejoin="round"
          strokeLinecap="round"
        />
      </svg>

      <div className="flex items-center justify-between text-[11px] text-[#9A9A9E]">
        <span>Speed cap</span>
        <span className="font-mono tabular-nums text-[#F2F2F2]">
          {limitKbps > 0 ? `${limitKbps} KB/s` : 'Unlimited'}
        </span>
      </div>
    </div>
  );
}
