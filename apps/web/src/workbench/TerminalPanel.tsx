import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Terminal } from "@xterm/xterm";
import { FitAddon } from "@xterm/addon-fit";
import "@xterm/xterm/css/xterm.css";
import { HostApiError } from "../api/hostClient";
import type { HostTerminalInfoDto } from "../api/types";
import { BrandIcon } from "../features/shared/BrandAssets";
import { useI18n } from "../i18n";
import { useConnectionStore } from "../stores/connectionStore";
import { useSettingsStore } from "../stores/settingsStore";
import { useWorkbenchStore } from "../stores/workbenchStore";
import { Button, IconButton } from "../ui";
import type { WorkbenchPanelContext } from "./registry";

function readCssVar(name: string, fallback: string): string {
  if (typeof window === "undefined") return fallback;
  const val = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return val || fallback;
}

export default function TerminalPanel({ context }: { context: WorkbenchPanelContext }) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const dark = useSettingsStore((s) => s.dark);
  const themePreset = useSettingsStore((s) => s.themePreset);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const setTabPayload = useWorkbenchStore((s) => s.setTabPayload);
  const initialFreshRef = useRef(Boolean(context.payload?.fresh));
  const targetBotId = context.scopeId || context.botId || "home";
  const savedTermIdRef = useRef<string | null>(
    typeof context.payload?.termId === "string" && context.payload.termId.trim()
      ? context.payload.termId.trim()
      : null,
  );

  const [termInfo, setTermInfo] = useState<HostTerminalInfoDto | null>(null);
  const [exitCode, setExitCode] = useState<number | null>(null);
  const [disconnected, setDisconnected] = useState(false);
  const [reconnecting, setReconnecting] = useState(false);
  const [remoteUnsupported, setRemoteUnsupported] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const hostRef = useRef<HTMLDivElement | null>(null);
  const xtermRef = useRef<Terminal | null>(null);
  const fitRef = useRef<FitAddon | null>(null);
  const termIdRef = useRef<string | null>(null);
  const streamStopRef = useRef<(() => void) | null>(null);
  const reconnectTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const reconnectAttemptRef = useRef(0);
  const attachGenRef = useRef(0);
  const mountedRef = useRef(true);

  const clearReconnectTimer = useCallback(() => {
    if (reconnectTimerRef.current !== null) {
      clearTimeout(reconnectTimerRef.current);
      reconnectTimerRef.current = null;
    }
  }, []);

  const attachTerminal = useCallback(
    async (fresh: boolean, isRetry = false) => {
      if (!client) return;
      clearReconnectTimer();
      if (!isRetry) {
        reconnectAttemptRef.current = 0;
      }
      const gen = ++attachGenRef.current;
      streamStopRef.current?.();
      streamStopRef.current = null;
      setError(null);
      setRemoteUnsupported(false);
      setExitCode(null);
      setDisconnected(false);
      if (!isRetry) setReconnecting(false);

      if (fresh) {
        savedTermIdRef.current = null;
      }

      try {
        const term = xtermRef.current;
        const info = await client.createTerminal({
          botId: targetBotId,
          fresh,
          termId: !fresh ? savedTermIdRef.current ?? termIdRef.current ?? undefined : undefined,
          cols: term && term.cols > 0 ? term.cols : undefined,
          rows: term && term.rows > 0 ? term.rows : undefined,
        });
        if (!mountedRef.current || attachGenRef.current !== gen) {
          return;
        }
        reconnectAttemptRef.current = 0;
        setReconnecting(false);
        setDisconnected(false);
        setTermInfo(info);
        termIdRef.current = info.id;
        savedTermIdRef.current = info.id;
        if (context.tabId) {
          setTabPayload(context.tabId, { termId: info.id, fresh: false }, context.scopeId);
        }

        if (!term) return;

        let wroteInitialHistory = false;
        term.reset();
        if (info.history) {
          term.write(info.history);
          wroteInitialHistory = true;
        }
        fitRef.current?.fit();
        if (term.cols > 0 && term.rows > 0) {
          void client.resizeTerminal(info.id, term.cols, term.rows).catch(() => void 0);
        }
        term.focus();

        const stop = client.streamTerminal(
          info.id,
          (frame) => {
            if (attachGenRef.current !== gen || xtermRef.current !== term) return;
            if ((frame.type === "chunk" || frame.type === "output") && frame.data) {
              term.write(frame.data);
            } else if (frame.type === "history" && frame.data && !wroteInitialHistory) {
              wroteInitialHistory = true;
              term.write(frame.data);
            } else if (frame.type === "exit") {
              setExitCode(frame.exitCode ?? 0);
            }
          },
          (err) => {
            if (!mountedRef.current || attachGenRef.current !== gen) return;
            if (err instanceof HostApiError && (err.code === "remote_terminal_unsupported" || err.status === 409)) {
              setReconnecting(false);
              setRemoteUnsupported(true);
              return;
            }
            const attempt = reconnectAttemptRef.current;
            if (attempt < 3) {
              reconnectAttemptRef.current = attempt + 1;
              setReconnecting(true);
              setDisconnected(false);
              clearReconnectTimer();
              reconnectTimerRef.current = setTimeout(() => {
                reconnectTimerRef.current = null;
                void attachTerminal(false, true);
              }, 1000 * 2 ** attempt);
            } else {
              setReconnecting(false);
              setDisconnected(true);
              setError(err.message);
            }
          },
        );
        if (!mountedRef.current || attachGenRef.current !== gen) {
          stop();
          return;
        }
        streamStopRef.current = stop;
      } catch (err) {
        if (!mountedRef.current || attachGenRef.current !== gen) return;
        setReconnecting(false);
        if (err instanceof HostApiError && (err.code === "remote_terminal_unsupported" || err.status === 409)) {
          setRemoteUnsupported(true);
          return;
        }
        setError(err instanceof Error ? err.message : "Failed to start terminal");
      }
    },
    [clearReconnectTimer, client, context.scopeId, context.tabId, setTabPayload, targetBotId],
  );

  useEffect(() => {
    mountedRef.current = true;
    const container = hostRef.current;
    if (!container) return undefined;

    const term = new Terminal({
      cursorBlink: true,
      convertEol: false,
      fontSize: 12.5,
      lineHeight: 1.4,
      fontFamily: readCssVar("--pi-font-mono", "ui-monospace, monospace"),
      theme: {
        background: readCssVar("--pi-code-bg", "#141418"),
        foreground: readCssVar("--pi-ink", "#f5f5f7"),
        cursor: readCssVar("--pi-accent", "#ffffff"),
        selectionBackground: readCssVar("--pi-accent-soft", "#333344"),
      },
    });
    const fit = new FitAddon();
    term.loadAddon(fit);
    term.open(container);
    fit.fit();

    xtermRef.current = term;
    fitRef.current = fit;

    const dataSub = term.onData((data) => {
      const id = termIdRef.current;
      if (id && client) {
        void client.sendTerminalInput(id, data).catch((err) => {
          setError(err instanceof Error ? err.message : "Failed to send input");
        });
      }
    });

    const resizeSub = term.onResize(({ cols, rows }) => {
      const id = termIdRef.current;
      if (id && client && cols > 0 && rows > 0) {
        void client.resizeTerminal(id, cols, rows).catch(() => void 0);
      }
    });

    const ro = new ResizeObserver(() => {
      if (container.clientWidth < 20 || container.clientHeight < 20) return;
      try {
        fit.fit();
      } catch {
        void 0;
      }
    });
    ro.observe(container);

    const startFresh = initialFreshRef.current;
    initialFreshRef.current = false;
    void attachTerminal(startFresh);

    return () => {
      mountedRef.current = false;
      attachGenRef.current += 1;
      clearReconnectTimer();
      ro.disconnect();
      dataSub.dispose();
      resizeSub.dispose();
      streamStopRef.current?.();
      streamStopRef.current = null;
      term.dispose();
      xtermRef.current = null;
      fitRef.current = null;
    };
  }, [attachTerminal, clearReconnectTimer, client]);

  useEffect(() => {
    if (context.isActiveTab) {
      requestAnimationFrame(() => {
        try {
          fitRef.current?.fit();
          xtermRef.current?.focus();
        } catch {
          void 0;
        }
      });
    }
  }, [context.isActiveTab]);

  useEffect(() => {
    const term = xtermRef.current;
    if (!term) return;
    term.options.theme = {
      background: readCssVar("--pi-code-bg", "#141418"),
      foreground: readCssVar("--pi-ink", "#f5f5f7"),
      cursor: readCssVar("--pi-accent", "#ffffff"),
      selectionBackground: readCssVar("--pi-accent-soft", "#333344"),
    };
  }, [dark, themePreset]);

  const remoteDeviceLabel = useMemo(() => {
    if (!termInfo?.isRemote || !termInfo.deviceId) return null;
    return relayDevices.find((d) => d.deviceId === termInfo.deviceId)?.name || termInfo.deviceId;
  }, [relayDevices, termInfo?.deviceId, termInfo?.isRemote]);

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div
        className="flex h-[36px] shrink-0 items-center justify-between gap-2 px-3"
        style={{ borderBottom: "0.5px solid var(--pi-hairline)" }}
      >
        <div className="flex min-w-0 items-center gap-2">
          {remoteDeviceLabel && (
            <span
              className="shrink-0 rounded px-1.5 py-0.5 text-[10.5px] font-medium"
              style={{ background: "var(--pi-accent-soft)", color: "var(--pi-accent)" }}
            >
              {remoteDeviceLabel}
            </span>
          )}
          {termInfo && (
            <span
              className="truncate text-[11.5px]"
              style={{ fontFamily: "var(--pi-font-mono)", color: "var(--pi-ink-secondary)" }}
            >
              {termInfo.shell.split("/").pop()} · {termInfo.cwd}
            </span>
          )}
        </div>

        <div className="flex shrink-0 items-center gap-1">
          <IconButton
            size="sm"
            label={t("term.newSession")}
            onClick={() => void attachTerminal(true)}
          >
            <BrandIcon name="action/add" size={14} />
          </IconButton>
          <IconButton
            size="sm"
            label={t("term.clear")}
            onClick={() => xtermRef.current?.clear()}
          >
            <BrandIcon name="action/delete" size={13.5} />
          </IconButton>
          <IconButton
            size="sm"
            label={t("term.restart")}
            onClick={() => {
              const id = termIdRef.current;
              if (client && id) {
                void client.deleteTerminal(id).finally(() => void attachTerminal(true));
              } else {
                void attachTerminal(true);
              }
            }}
          >
            <BrandIcon name="action/retry" size={13.5} />
          </IconButton>
        </div>
      </div>

      {(reconnecting || disconnected) && (
        <div
          className="flex items-center justify-between px-3 py-1.5 text-[12px]"
          style={{
            background: "var(--pi-wash)",
            color: disconnected ? "var(--pi-warning)" : "var(--pi-ink-secondary)",
          }}
        >
          <span>{reconnecting ? t("term.reconnecting") : t("term.disconnected")}</span>
          <Button variant="secondary" size="sm" onClick={() => void attachTerminal(false)}>
            {t("term.reconnect")}
          </Button>
        </div>
      )}

      {remoteUnsupported && (
        <div
          className="px-3 py-2 text-[12px]"
          style={{
            background: "var(--pi-wash)",
            color: "var(--pi-ink-secondary)",
          }}
        >
          {t("term.remoteUnsupported")}
        </div>
      )}

      {error && (
        <div className="px-3 py-1.5 text-[12px]" style={{ color: "var(--pi-danger)" }}>
          {error}
        </div>
      )}

      {exitCode !== null && (
        <div
          className="flex items-center justify-between px-3 py-1.5 text-[12px]"
          style={{ background: "var(--pi-wash)", color: "var(--pi-ink-secondary)" }}
        >
          <span>{t("term.exited", { code: exitCode })}</span>
          <Button variant="secondary" size="sm" onClick={() => void attachTerminal(true)}>
            {t("term.restart")}
          </Button>
        </div>
      )}

      <div
        ref={hostRef}
        data-shortcut-ignore="true"
        onMouseDown={() => xtermRef.current?.focus()}
        className="min-h-0 flex-1 overflow-hidden p-2"
        style={{ background: "var(--pi-code-bg)" }}
      />
    </div>
  );
}
