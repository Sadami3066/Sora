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

export interface AutoSaveUnmountCheck {
  enabled: boolean;
  serializedKey: string;
  lastSavedKey: string;
  baselineKey: string;
  inFlightKey: string | null;
}

export function shouldFlushAutoSaveOnUnmount(check: AutoSaveUnmountCheck): boolean {
  return (
    check.enabled &&
    check.serializedKey !== check.lastSavedKey &&
    check.serializedKey !== check.baselineKey &&
    check.inFlightKey !== check.serializedKey
  );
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
  const inFlightKeyRef = useRef<string | null>(null);
  const resetGenerationRef = useRef(0);
  const rerunRequestedRef = useRef(false);
  const pendingOverrideRef = useRef<{ value?: T; key?: string } | null>(null);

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
    resetGenerationRef.current += 1;
    rerunRequestedRef.current = false;
    pendingOverrideRef.current = null;
    inFlightKeyRef.current = null;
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
        if (overrideValue !== undefined || overrideKey !== undefined) {
          pendingOverrideRef.current = { value: overrideValue, key: overrideKey };
        }
        await inFlightRef.current;
        return;
      }

      const gen = resetGenerationRef.current;
      const run = async () => {
        clearSavedTimer();
        inFlightKeyRef.current = targetKey;
        if (mountedRef.current) {
          setStatus("saving");
          setError(null);
        }
        try {
          await latestRef.current.onSave(targetValue);
          if (gen !== resetGenerationRef.current) return;
          lastSavedKeyRef.current = targetKey;
          if (mountedRef.current) {
            setStatus("saved");
            setError(null);
            savedResetTimerRef.current = setTimeout(() => {
              if (mountedRef.current && gen === resetGenerationRef.current) {
                setStatus((prev) => (prev === "saved" ? "idle" : prev));
              }
            }, 1800);
          }
        } catch (err) {
          if (gen !== resetGenerationRef.current) return;
          if (mountedRef.current) {
            setStatus("error");
            setError(err instanceof Error ? err.message : String(err));
          }
        } finally {
          inFlightRef.current = null;
          inFlightKeyRef.current = null;
          if (rerunRequestedRef.current && gen === resetGenerationRef.current) {
            rerunRequestedRef.current = false;
            const pending = pendingOverrideRef.current;
            pendingOverrideRef.current = null;
            const cur = latestRef.current;
            const rerunKey = pending?.key ?? cur.serializedKey;
            if (cur.enabled && rerunKey !== lastSavedKeyRef.current) {
              void executeSave(pending?.value, pending?.key);
            }
          } else {
            rerunRequestedRef.current = false;
            pendingOverrideRef.current = null;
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
        shouldFlushAutoSaveOnUnmount({
          enabled: cur.enabled,
          serializedKey: cur.serializedKey,
          lastSavedKey: lastSavedKeyRef.current,
          baselineKey: cur.baselineKey,
          inFlightKey: inFlightKeyRef.current,
        })
      ) {
        clearDebounce();
        void Promise.resolve(cur.onSave(cur.value)).catch(() => {});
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
