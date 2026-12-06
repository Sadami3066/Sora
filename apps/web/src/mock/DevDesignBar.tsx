import { useEffect, useState } from "react";
import { IconCrosshair, IconWifiOff } from "@tabler/icons-react";
import { BrandIcon } from "../features/shared/BrandAssets";
import { useConnectionStore } from "../stores/connectionStore";
import { useSessionStore } from "../stores/sessionStore";
import { useSettingsStore } from "../stores/settingsStore";
import { useDesignPreviewStore, type PreviewJumpCommand } from "./designPreviewStore";
import { MockHostClient } from "./mockHostClient";

interface HoverRect {
  id: string;
  top: number;
  left: number;
  width: number;
  height: number;
}

function resolveUiIdFromNode(target: EventTarget | null): { id: string; el: HTMLElement } | null {
  let el = target instanceof HTMLElement ? target : null;
  while (el && el !== document.body) {
    if (el.dataset.devDesignBar === "true") return null;
    if (el.dataset.uiId) {
      return { id: el.dataset.uiId, el };
    }
    el = el.parentElement;
  }
  return null;
}

export default function DevDesignBar() {
  const panelOpen = useDesignPreviewStore((s) => s.panelOpen);
  const inspectMode = useDesignPreviewStore((s) => s.inspectMode);
  const hostOfflineSim = useDesignPreviewStore((s) => s.hostOfflineSim);
  const lastCopiedId = useDesignPreviewStore((s) => s.lastCopiedId);
  const setPanelOpen = useDesignPreviewStore((s) => s.setPanelOpen);
  const togglePanel = useDesignPreviewStore((s) => s.togglePanel);
  const setInspectMode = useDesignPreviewStore((s) => s.setInspectMode);
  const setHostOfflineSim = useDesignPreviewStore((s) => s.setHostOfflineSim);
  const setLastCopiedId = useDesignPreviewStore((s) => s.setLastCopiedId);
  const requestJump = useDesignPreviewStore((s) => s.requestJump);

  const client = useConnectionStore((s) => s.client);
  const activeSessionId = useSessionStore((s) =>
    s.activeBotId ? s.sessionIdByBot[s.activeBotId] ?? "" : "",
  );
  const dark = useSettingsStore((s) => s.dark);
  const setAppearance = useSettingsStore((s) => s.setAppearance);

  const [hoverRect, setHoverRect] = useState<HoverRect | null>(null);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.altKey && !e.metaKey && !e.ctrlKey && e.key.toLowerCase() === "d") {
        e.preventDefault();
        togglePanel();
        return;
      }
      if (e.key === "Escape" && inspectMode) {
        e.preventDefault();
        setInspectMode(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [inspectMode, setInspectMode, togglePanel]);

  useEffect(() => {
    if (!inspectMode) {
      setHoverRect(null);
      return undefined;
    }

    const onMove = (e: MouseEvent) => {
      const hit = resolveUiIdFromNode(e.target);
      if (!hit) {
        setHoverRect(null);
        return;
      }
      const rect = hit.el.getBoundingClientRect();
      setHoverRect({
        id: hit.id,
        top: rect.top,
        left: rect.left,
        width: rect.width,
        height: rect.height,
      });
    };

    const onClick = (e: MouseEvent) => {
      const hit = resolveUiIdFromNode(e.target);
      if (!hit) return;
      e.preventDefault();
      e.stopPropagation();
      const label = `[${hit.id}]`;
      void navigator.clipboard?.writeText(label).catch(() => void 0);
      setLastCopiedId(label);
      setInspectMode(false);
    };

    window.addEventListener("mousemove", onMove, true);
    window.addEventListener("click", onClick, true);
    return () => {
      window.removeEventListener("mousemove", onMove, true);
      window.removeEventListener("click", onClick, true);
    };
  }, [inspectMode, setInspectMode, setLastCopiedId]);

  useEffect(() => {
    if (!lastCopiedId) return undefined;
    const t = setTimeout(() => setLastCopiedId(null), 2600);
    return () => clearTimeout(t);
  }, [lastCopiedId, setLastCopiedId]);

  const jumpButtons: Array<{ label: string; cmd: PreviewJumpCommand }> = [
    { label: "富对话", cmd: { kind: "rich_chat" } },
    { label: "欢迎页", cmd: { kind: "empty_hero" } },
    { label: "调度协作", cmd: { kind: "super_main" } },
    { label: "多端互联", cmd: { kind: "management", section: "devices" } },
    { label: "协作团队", cmd: { kind: "management", section: "super" } },
    { label: "常规设置", cmd: { kind: "management", section: "general" } },
    { label: "外观", cmd: { kind: "management", section: "appearance" } },
  ];

  const handleToggleHostOffline = () => {
    const next = !hostOfflineSim;
    setHostOfflineSim(next);
    if (client instanceof MockHostClient) {
      client.setSimulatedHostOffline(next);
    }
  };

  const handleTriggerStream = () => {
    if (client instanceof MockHostClient) {
      requestJump({ kind: "rich_chat" });
      setTimeout(() => {
        const targetId = activeSessionId || "mock-sess-design-review";
        client.triggerSampleStream(targetId);
      }, 60);
    }
  };

  return (
    <>
      {hoverRect && (
        <div
          className="pointer-events-none fixed z-[90]"
          style={{
            top: hoverRect.top,
            left: hoverRect.left,
            width: hoverRect.width,
            height: hoverRect.height,
            outline: "2px solid var(--pi-accent)",
            outlineOffset: -1,
            background: "color-mix(in oklab, var(--pi-accent) 10%, transparent)",
            borderRadius: 6,
          }}
        >
          <span
            className="absolute -top-6 left-0 rounded px-1.5 py-0.5 text-[11px] font-semibold whitespace-nowrap"
            style={{
              background: "var(--pi-accent)",
              color: "var(--pi-on-accent)",
              fontFamily: "var(--pi-font-mono)",
            }}
          >
            {hoverRect.id}
          </span>
        </div>
      )}

      <div
        data-dev-design-bar="true"
        className="fixed top-[48px] right-3 z-[95] flex flex-col items-end gap-1.5"
      >
        {lastCopiedId && (
          <div
            className="rounded-md px-2.5 py-1 text-[11.5px] font-medium shadow-md"
            style={{
              background: "var(--pi-ink)",
              color: "var(--pi-canvas)",
              fontFamily: "var(--pi-font-mono)",
            }}
          >
            已复制元素标识：{lastCopiedId}
          </div>
        )}

        {!panelOpen ? (
          <button
            type="button"
            onClick={() => setPanelOpen(true)}
            className="flex items-center gap-1.5 rounded-md px-2.5 py-1.5 text-[11.5px] font-medium shadow-md transition-colors hover:bg-[var(--pi-hover)]"
            style={{
              background: "var(--pi-raised)",
              color: "var(--pi-ink)",
              border: "1px solid var(--pi-hairline)",
            }}
          >
            <BrandIcon name="system/theme" size={13.5} />
            <span>预览工具 · Alt+D</span>
          </button>
        ) : (
          <div
            className="w-[296px] max-w-[calc(100vw-24px)] space-y-2.5 rounded-lg p-3 shadow-xl"
            style={{
              background: "var(--pi-raised)",
              color: "var(--pi-ink)",
              border: "1px solid var(--pi-hairline)",
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-1.5 text-[12px] font-semibold">
                <BrandIcon name="system/theme" size={14} />
                <span>Orbit Preview</span>
                <span className="text-[11px] font-normal" style={{ color: "var(--pi-ink-tertiary)" }}>
                  Alt+D
                </span>
              </div>
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  onClick={() => setAppearance(dark ? "light" : "dark")}
                  title={dark ? "切换到浅色" : "切换到深色"}
                  className="flex h-6 w-6 items-center justify-center rounded transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  {dark ? <BrandIcon name="system/today" size={14} /> : <BrandIcon name="system/appearance" size={14} />}
                </button>
                <button
                  type="button"
                  onClick={() => setPanelOpen(false)}
                  title="收起面板"
                  className="flex h-6 w-6 items-center justify-center rounded transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  <BrandIcon name="navigation/close" size={14} />
                </button>
              </div>
            </div>

            <div className="flex flex-wrap gap-1">
              {jumpButtons.map((btn) => (
                <button
                  key={btn.label}
                  type="button"
                  onClick={() => requestJump(btn.cmd)}
                  className="rounded px-2 py-1 text-[11px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{
                    background: "var(--pi-chrome)",
                    color: "var(--pi-ink-secondary)",
                    border: "1px solid var(--pi-canvas-border)",
                  }}
                >
                  {btn.label}
                </button>
              ))}
            </div>

            <div
              className="flex flex-wrap items-center gap-1.5 pt-2"
              style={{ borderTop: "1px solid var(--pi-canvas-border)" }}
            >
              <button
                type="button"
                onClick={() => setInspectMode(!inspectMode)}
                className="inline-flex items-center gap-1 rounded px-2 py-1 text-[11px] font-medium transition-colors"
                style={{
                  background: inspectMode ? "var(--pi-accent)" : "var(--pi-chrome)",
                  color: inspectMode ? "var(--pi-on-accent)" : "var(--pi-ink-secondary)",
                  border: "1px solid var(--pi-canvas-border)",
                }}
              >
                <IconCrosshair size={12.5} stroke={1.8} />
                <span>{inspectMode ? "点选元素中… (Esc)" : "指认元素"}</span>
              </button>

              <button
                type="button"
                onClick={handleTriggerStream}
                className="inline-flex items-center gap-1 rounded px-2 py-1 text-[11px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  background: "var(--pi-chrome)",
                  color: "var(--pi-ink-secondary)",
                  border: "1px solid var(--pi-canvas-border)",
                }}
              >
                <BrandIcon name="action/play" size={12} />
                <span>模拟流式</span>
              </button>

              <button
                type="button"
                onClick={handleToggleHostOffline}
                className="inline-flex items-center gap-1 rounded px-2 py-1 text-[11px] font-medium transition-colors"
                style={{
                  background: hostOfflineSim ? "var(--pi-warning)" : "var(--pi-chrome)",
                  color: hostOfflineSim ? "var(--pi-on-accent)" : "var(--pi-ink-secondary)",
                  border: "1px solid var(--pi-canvas-border)",
                }}
              >
                <IconWifiOff size={12} stroke={1.8} />
                <span>{hostOfflineSim ? "离线中" : "主设备离线"}</span>
              </button>
            </div>
          </div>
        )}
      </div>
    </>
  );
}
