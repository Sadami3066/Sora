import { Component, lazy, Suspense, type ReactNode, useEffect, useMemo, useState } from "react";
import { OnboardingFlow } from "./features/onboarding/OnboardingFlow";
import { BrandIcon } from "./features/shared/BrandAssets";
import { AppShell } from "./features/shell/AppShell";
import { ConnectionScreen } from "./features/shell/ConnectionScreen";
import { I18nContext, translate } from "./i18n";
import { applyUiStyleAttribute, isMockMode, useDesignPreviewStore } from "./mock/designPreviewStore";
import { isElectronApp } from "./platform/bridge";
import { useConnectionStore } from "./stores/connectionStore";
import { useSettingsStore } from "./stores/settingsStore";
import { Button, TooltipProvider } from "./ui";
import { registerWorkbenchPanel } from "./workbench/registry";

const FilesTabIcon = ({ size = 15 }: { size?: number }) => (
  <BrandIcon name="file/folder_closed" size={size} />
);
const TerminalTabIcon = ({ size = 15 }: { size?: number }) => (
  <BrandIcon name="system/terminal" size={size} />
);
const BrowserTabIcon = ({ size = 15 }: { size?: number }) => (
  <BrandIcon name="system/language" size={size} />
);

const DevDesignBar = import.meta.env.DEV
  ? lazy(() => import("./mock/DevDesignBar"))
  : null;

registerWorkbenchPanel({
  id: "files",
  labelKey: "wb.filesTitle",
  icon: FilesTabIcon,
  order: 10,
  Component: lazy(() => import("./workbench/FilesWorkspacePanel")),
});

registerWorkbenchPanel({
  id: "terminal",
  labelKey: "wb.terminalTitle",
  icon: TerminalTabIcon,
  order: 30,
  Component: lazy(() => import("./workbench/TerminalPanel")),
});

registerWorkbenchPanel({
  id: "browser",
  labelKey: "wb.browserTitle",
  icon: BrowserTabIcon,
  order: 40,
  requiresElectron: true,
  isAvailable: (ctx) => !ctx.isRemote,
  Component: lazy(() => import("./workbench/BrowserPanel")),
});

class AppErrorBoundary extends Component<
  { children: ReactNode },
  { error: Error | null }
> {
  state: { error: Error | null } = { error: null };

  static getDerivedStateFromError(error: Error): { error: Error } {
    return { error };
  }

  render() {
    if (this.state.error) {
      return (
        <div
          className="flex h-screen w-screen items-center justify-center p-6"
          style={{ background: "var(--pi-surface)", color: "var(--pi-ink)" }}
        >
          <div
            className="w-full max-w-[440px] space-y-3 rounded-[16px] p-6"
            style={{
              background: "var(--pi-paper)",
              border: "0.5px solid var(--pi-hairline)",
            }}
          >
            <div className="text-[15px] font-semibold" style={{ color: "var(--pi-danger)" }}>
              UI Render Error
            </div>
            <div
              className="max-h-36 overflow-auto rounded-[8px] px-3 py-2 text-[12px]"
              style={{
                background: "var(--pi-surface)",
                color: "var(--pi-ink-secondary)",
                fontFamily: "var(--pi-font-mono)",
              }}
            >
              {this.state.error.message}
            </div>
            <div className="flex justify-end">
              <Button variant="primary" size="sm" onClick={() => window.location.reload()}>
                Reload
              </Button>
            </div>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}

const ONBOARDING_STORAGE_KEY = "sora:onboardingCompleted:v1";

function readOnboardingCompleted(): boolean {
  if (typeof window === "undefined") return true;
  try {
    return window.localStorage.getItem(ONBOARDING_STORAGE_KEY) === "1";
  } catch {
    return true;
  }
}

function writeOnboardingCompleted(): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(ONBOARDING_STORAGE_KEY, "1");
  } catch {
    return;
  }
}

export default function App() {
  const status = useConnectionStore((s) => s.status);
  const error = useConnectionStore((s) => s.error);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const bootstrap = useConnectionStore((s) => s.bootstrap);
  const reconnect = useConnectionStore((s) => s.reconnect);
  const disconnect = useConnectionStore((s) => s.disconnect);
  const submitBrowserToken = useConnectionStore((s) => s.submitBrowserToken);

  const locale = useSettingsStore((s) => s.locale);
  const dark = useSettingsStore((s) => s.dark);
  const appearance = useSettingsStore((s) => s.appearance);
  const applyLocalTheme = useSettingsStore((s) => s.applyLocalTheme);
  const providers = useSettingsStore((s) => s.providers);
  const settingsLoaded = useSettingsStore((s) => s.hostSettings !== null);
  const uiStyle = useDesignPreviewStore((s) => s.uiStyle);
  const mockPreviewActive = isMockMode();

  const [onboardingDone, setOnboardingDone] = useState<boolean>(readOnboardingCompleted);

  useEffect(() => {
    applyUiStyleAttribute(uiStyle);
  }, [uiStyle]);

  const isElectron = Boolean(desktopEnv?.isElectron) || isElectronApp();
  const hasConfiguredProvider = useMemo(
    () => providers.some((p) => p.configured),
    [providers],
  );

  useEffect(() => {
    if (status === "live" && settingsLoaded && hasConfiguredProvider && !onboardingDone) {
      writeOnboardingCompleted();
      setOnboardingDone(true);
    }
  }, [hasConfiguredProvider, onboardingDone, settingsLoaded, status]);

  useEffect(() => {
    applyLocalTheme();
    if (appearance !== "system" || typeof window === "undefined" || !window.matchMedia) {
      return undefined;
    }
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    const listener = () => applyLocalTheme();
    mq.addEventListener?.("change", listener);
    return () => mq.removeEventListener?.("change", listener);
  }, [appearance, applyLocalTheme]);

  useEffect(() => {
    void bootstrap();
    return () => disconnect();
  }, [bootstrap, disconnect]);

  const i18nValue = useMemo(
    () => ({
      locale,
      t: (key: Parameters<typeof translate>[1], params?: Record<string, string | number>) =>
        translate(locale, key, params),
    }),
    [locale],
  );

  return (
    <AppErrorBoundary>
      <TooltipProvider>
        <I18nContext.Provider value={i18nValue}>
          {status === "live" ? (
            settingsLoaded && !onboardingDone && !hasConfiguredProvider ? (
              <OnboardingFlow
                onComplete={() => {
                  writeOnboardingCompleted();
                  setOnboardingDone(true);
                }}
              />
            ) : (
              <AppShell />
            )
          ) : (
            <ConnectionScreen
              phase={status}
              dark={dark}
              isElectron={isElectron}
              error={error}
              onRetry={() => void reconnect()}
              onSubmitToken={(tok) => void submitBrowserToken(tok)}
            />
          )}
          {DevDesignBar && mockPreviewActive && status === "live" && (
            <Suspense fallback={null}>
              <DevDesignBar />
            </Suspense>
          )}
        </I18nContext.Provider>
      </TooltipProvider>
    </AppErrorBoundary>
  );
}
