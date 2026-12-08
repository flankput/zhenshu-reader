import { useEffect, useState } from 'react';
import { getSampleImage } from '../data/sampleBooks';
import { resolveImagePath } from './markdown';
import { resolvePdfImage } from './imageStore';

/** Local PDF assets live in IndexedDB; only their transient blob URLs reach the DOM. */
export function useResolvedImage(src: string, retryKey = 0) {
  const [resolved, setResolved] = useState<string | undefined>(undefined);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    setFailed(false);
    const local = getSampleImage(src) ?? resolveImagePath(src);
    if (local && !src.startsWith('pdf-image://')) { setResolved(local); return () => controller.abort(); }
    setResolved(undefined);
    resolvePdfImage(src, controller.signal).then((url) => {
      if (controller.signal.aborted) return;
      if (url) setResolved(url); else setFailed(true);
    }).catch(() => { if (!controller.signal.aborted) setFailed(true); });
    return () => controller.abort();
  }, [src, retryKey]);
  return { src: resolved, failed };
}
