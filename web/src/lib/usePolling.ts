import { useCallback, useEffect, useState, type DependencyList } from 'react';

export interface PollingState<T> {
  data: T | undefined;
  error: unknown;
  /** Still waiting: the result is not ready and attempts are left. */
  polling: boolean;
  /** No result after all attempts: the UI offers a manual retry. */
  gaveUp: boolean;
  restart(): void;
}

export interface PollingOptions {
  intervalMs?: number;
  maxAttempts?: number;
}

/**
 * Repeats `load` until `isReady(result)` — for results built asynchronously on the server
 * (the shopping list after plan confirmation, ADR-9). Requests never overlap: the next one is scheduled
 * after the previous answer. A request error stops polling; unmounting cancels it.
 */
export function usePolling<T>(load: () => Promise<T>, isReady: (result: T) => boolean, deps: DependencyList,
                              { intervalMs = 2000, maxAttempts = 30 }: PollingOptions = {}): PollingState<T> {
  const [data, setData] = useState<T>();
  const [error, setError] = useState<unknown>();
  const [polling, setPolling] = useState(true);
  const [gaveUp, setGaveUp] = useState(false);
  const [version, setVersion] = useState(0);

  useEffect(() => {
    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    setPolling(true);
    setGaveUp(false);
    setError(undefined);

    const attempt = async (n: number) => {
      try {
        const result = await load();
        if (!active) return;
        setData(result);
        if (isReady(result)) {
          setPolling(false);
        } else if (n >= maxAttempts) {
          setPolling(false);
          setGaveUp(true);
        } else {
          timer = setTimeout(() => void attempt(n + 1), intervalMs);
        }
      } catch (e) {
        if (!active) return;
        setError(e);
        setPolling(false);
      }
    };
    void attempt(1);

    return () => {
      active = false;
      clearTimeout(timer);
    };
    // load and isReady are expected to change only with deps
  }, [...deps, version, intervalMs, maxAttempts]);

  const restart = useCallback(() => setVersion((v) => v + 1), []);
  return { data, error, polling, gaveUp, restart };
}
