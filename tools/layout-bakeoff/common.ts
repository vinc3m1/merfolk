// Shared settings and helpers for the JS runners.
export const NODE_SEP = 50;
export const RANK_SEP = 50;
export const PAD = 20; // group padding on every side
export const opts = { nodeSep: NODE_SEP, edgeSep: 16, rankSep: RANK_SEP, portSep: 20 };

// Flattens an SVG path made of M, L, C and Q commands into points.
export function flattenPath(d: string, pieces = 8): number[][] {
  const re = /([MLCQ])([^MLCQ]*)/g;
  const pts: number[][] = [];
  let m: RegExpExecArray | null;
  let at = [0, 0];
  while ((m = re.exec(d))) {
    const v = m[2].trim().split(/[\s,]+/).filter(Boolean).map(Number);
    if (m[1] === 'M' || m[1] === 'L') { at = [v[0], v[1]]; pts.push(at); continue; }
    if (m[1] === 'C') {
      const [x1, y1, x2, y2, x, y] = v;
      for (let i = 1; i <= pieces; i++) {
        const t = i / pieces, u = 1 - t;
        pts.push([u * u * u * at[0] + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x, u * u * u * at[1] + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y]);
      }
      at = [x, y];
    } else {
      const [x1, y1, x, y] = v;
      for (let i = 1; i <= pieces; i++) {
        const t = i / pieces, u = 1 - t;
        pts.push([u * u * at[0] + 2 * u * t * x1 + t * t * x, u * u * at[1] + 2 * u * t * y1 + t * t * y]);
      }
      at = [x, y];
    }
  }
  return pts;
}
