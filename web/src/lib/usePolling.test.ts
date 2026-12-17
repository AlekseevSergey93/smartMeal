import { describe, expect, it, vi } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { usePolling } from './usePolling';

describe('usePolling', () => {
  it('repeats until the result is ready', async () => {
    const load = vi.fn()
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce(['list']);
    const { result } = renderHook(() => usePolling(load, (r: string[]) => r.length > 0, [], { intervalMs: 1 }));

    await waitFor(() => expect(result.current.data).toEqual(['list']));
    expect(load).toHaveBeenCalledTimes(3);
    expect(result.current.polling).toBe(false);
    expect(result.current.gaveUp).toBe(false);
  });

  it('gives up after the last attempt and can be restarted', async () => {
    const load = vi.fn().mockResolvedValue([]);
    const { result } = renderHook(() =>
      usePolling(load, (r: string[]) => r.length > 0, [], { intervalMs: 1, maxAttempts: 3 }));

    await waitFor(() => expect(result.current.gaveUp).toBe(true));
    expect(load).toHaveBeenCalledTimes(3);

    load.mockResolvedValue(['list']);
    act(() => result.current.restart());
    await waitFor(() => expect(result.current.data).toEqual(['list']));
    expect(result.current.gaveUp).toBe(false);
  });

  it('stops on an error', async () => {
    const load = vi.fn().mockRejectedValue(new Error('down'));
    const { result } = renderHook(() => usePolling(load, () => false, [], { intervalMs: 1 }));

    await waitFor(() => expect(result.current.error).toBeInstanceOf(Error));
    expect(result.current.polling).toBe(false);
    expect(load).toHaveBeenCalledTimes(1);
  });

  it('stops polling on unmount', async () => {
    vi.useFakeTimers();
    try {
      const load = vi.fn().mockResolvedValue([]);
      const { unmount } = renderHook(() => usePolling(load, (r: string[]) => r.length > 0, [], { intervalMs: 1000 }));
      await vi.advanceTimersByTimeAsync(0);
      unmount();
      await vi.advanceTimersByTimeAsync(5000);
      expect(load).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });
});
