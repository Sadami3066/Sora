import { useCallback, useEffect, useRef, useState } from "react";

export type AutoSaveStatus = "idle" | "saving" | "saved" | "error";

export interface UseAutoSaveOptions<T> {
  value: T;
  serializedKey: string;
  baselineKey: string;
  resetKey?: string | number;
  enabled: boolean;
  debounceMs?: number;
  onSave: (value: T) => Promise<void> | void;
}

export interface UseAutoSaveResult<T> {
  status: AutoSaveStatus;
  error: string | null;
  flush: () => Promise<void>;
  saveNow: (overrideValue?: T, overrideKey?: string) => Promise<void>;
  resetError: () => void;
}

export function useAutoSave<T>({
  value,
  serializedKey,
  baselineKey,
  resetKey,
  enabled,
  debounceMs = 450,
  onSave,
}: UseAutoSaveOptions<T>): UseAutoSaveResult<T> {
  const [status, setStatus] = useState<AutoSaveStatus>("idle");
  const [error, setError] = useState<string | null>(null);

  const latestRef = useRef({ value, serializedKey, baselineKey, enabled, onSave });
  latestRef.current = { value, serializedKey, baselineKey, enabled, onSave };

  const lastSavedKeyRef = useRef<string>(baselineKey);
  const debounceTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const savedResetTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const mountedRef = useRef(true);
  const inFlightRef = useRef<Promise<void> | null>(null);
  const rerunRequestedRef = useRef(false);

  const clearDebounce = useCallback(() => {
    if (debounceTimerRef.current !== null) {
      clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = null;
    }
  }, []);

  const clearSavedTimer = useCallback(() => {
    if (savedResetTimerRef.current !== null) {
      clearTimeout(savedResetTimerRef.current);
      savedResetTimerRef.current = null;
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      clearDebounce();
      clearSavedTimer();
    };
  }, [clearDebounce, clearSavedTimer]);

  // Reset tracking state when switching the edited entity (e.g. bot.id or group.id).
  useEffect(() => {
    clearDebounce();
    clearSavedTimer();
    lastSavedKeyRef.current = latestRef.current.baselineKey;
    setStatus("idle");
    setError(null);
  }, [clearDebounce, clearSavedTimer, resetKey]);

  // Sync baseline key if external state already matches (avoid spurious saves).
  useEffect(() => {
    if (inFlightRef.current) return;
    if (serializedKey === baselineKey) {
      lastSavedKeyRef.current = baselineKey;
    }
  }, [baselineKey, serializedKey]);

  const executeSave = useCallback(
    async (overrideValue?: T, overrideKey?: string) => {
      const targetKey = overrideKey ?? latestRef.current.serializedKey;
      const targetValue = overrideValue !== undefined ? overrideValue : latestRef.current.value;
      if (!latestRef.current.enabled) return;
      if (targetKey === lastSavedKeyRef.current && targetKey === latestRef.current.baselineKey) {
        return;
      }

      if (inFlightRef.current) {
        rerunRequestedRef.current = true;
        await inFlightRef.current;
        return;
      }

      const run = async () => {
        clearSavedTimer();
        if (mountedRef.current) {
          setStatus("saving");
          setError(null);
        }
        try {
          await latestRef.current.onSave(targetValue);
          lastSavedKeyRef.current = targetKey;
          if (mountedRef.current) {
            setStatus("saved");
            setError(null);
            savedResetTimerRef.current = setTimeout(() => {
              if (mountedRef.current) {
                setStatus((prev) => (prev === "saved" ? "idle" : prev));
              }
            }, 1800);
          }
        } catch (err) {
          if (mountedRef.current) {
            setStatus("error");
            setError(err instanceof Error ? err.message : String(err));
          }
        } finally {
          inFlightRef.current = null;
          if (rerunRequestedRef.current) {
            rerunRequestedRef.current = false;
            const cur = latestRef.current;
            if (cur.enabled && cur.serializedKey !== lastSavedKeyRef.current) {
              void executeSave();
            }
          }
        }
      };

      const promise = run();
      inFlightRef.current = promise;
      await promise;
    },
    [clearSavedTimer],
  );

  // Schedule debounced save whenever draft key diverges from persisted baseline/lastSaved.
  useEffect(() => {
    clearDebounce();
    if (!enabled) return;
    if (serializedKey === baselineKey && serializedKey === lastSavedKeyRef.current) return;
    if (serializedKey === lastSavedKeyRef.current) return;

    if (debounceMs <= 0) {
      void executeSave();
      return;
    }

    debounceTimerRef.current = setTimeout(() => {
      debounceTimerRef.current = null;
      void executeSave();
    }, debounceMs);

    return () => {
      clearDebounce();
    };
  }, [baselineKey, clearDebounce, debounceMs, enabled, executeSave, serializedKey]);

  const flush = useCallback(async () => {
    clearDebounce();
    const cur = latestRef.current;
    if (!cur.enabled) return;
    if (cur.serializedKey === cur.baselineKey && cur.serializedKey === lastSavedKeyRef.current) {
      return;
    }
    if (cur.serializedKey === lastSavedKeyRef.current) return;
    await executeSave();
  }, [clearDebounce, executeSave]);

  // Best-effort flush on unmount if user navigated away with an unsaved valid draft.
  useEffect(() => {
    return () => {
      const cur = latestRef.current;
      if (
        cur.enabled &&
        cur.serializedKey !== lastSavedKeyRef.current &&
        cur.serializedKey !== cur.baselineKey
      ) {
        clearDebounce();
        void cur.onSave(cur.value);
      }
    };
  }, [clearDebounce]);

  const saveNow = useCallback(
    async (overrideValue?: T, overrideKey?: string) => {
      clearDebounce();
      await executeSave(overrideValue, overrideKey);
    },
    [clearDebounce, executeSave],
  );

  const resetError = useCallback(() => {
    setError(null);
    setStatus("idle");
  }, []);

  return { status, error, flush, saveNow, resetError };
}
