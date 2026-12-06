import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useAutoSave } from "../../hooks/useAutoSave";
import { AutoSaveBadge } from "../shared/AutoSaveBadge";
import {
  IconAlertTriangle,
  IconBrowser,
} from "@tabler/icons-react";
import { formatAttachmentSize } from "../../api/mappers";
import { useI18n } from "../../i18n";
import {
  type BrowserDownloadItem,
  type BrowserHistoryEntry,
  type BrowserPermissionDecision,
  type BrowserPreferences,
  type BrowserSiteRule,
  type BrowserStorageSummary,
  browserClearAllData,
  browserClearCache,
  browserClearDomainCookies,
  browserClearDownloads,
  browserClearHistory,
  browserDeleteHistoryItem,
  browserGetDownloads,
  browserGetHistory,
  browserGetPreferences,
  browserGetStorageSummary,
  browserOpenDownload,
  browserSetPersistSession,
  browserUpdatePreferences,
  pickWorkspaceDirectory,
} from "../../platform/bridge";
import { useConnectionStore } from "../../stores/connectionStore";
import {
  type BrowserSearchEngine,
  DEFAULT_BROWSER_HOMEPAGE,
  useSettingsStore,
} from "../../stores/settingsStore";
import { Button, ConfirmDialog, IconButton, Input, Select, Switch } from "../../ui";
import { BrandIcon } from "../shared/BrandAssets";

const FALLBACK_PREFS: BrowserPreferences = {
  browserUseEnabled: true,
  externalLinkTarget: "builtin",
  localLinkTarget: "builtin",
  showFullUrl: false,
  commentScreenshotMode: "always",
  downloadDir: "",
  askBeforeDownload: false,
  historyAccessPolicy: "ask",
  defaultBrowsePolicy: "allow",
  defaultDownloadPolicy: "allow",
  siteRules: [],
  cdpEnabled: false,
};

export function BrowserSettings() {
  const { t } = useI18n();
  const isElectron = useConnectionStore((s) => Boolean(s.desktopEnv?.isElectron));
  const searchEngine = useSettingsStore((s) => s.browserSearchEngine);
  const setSearchEngine = useSettingsStore((s) => s.setBrowserSearchEngine);
  const browserHomepage = useSettingsStore((s) => s.browserHomepage);
  const setBrowserHomepage = useSettingsStore((s) => s.setBrowserHomepage);

  const [homepageDraft, setHomepageDraft] = useState(browserHomepage);
  const [prefs, setPrefs] = useState<BrowserPreferences>(FALLBACK_PREFS);
  const [summary, setSummary] = useState<BrowserStorageSummary | null>(null);
  const [historyItems, setHistoryItems] = useState<BrowserHistoryEntry[]>([]);
  const [downloads, setDownloads] = useState<BrowserDownloadItem[]>([]);
  const [showHistory, setShowHistory] = useState(false);
  const [showDownloads, setShowDownloads] = useState(false);
  const [showSites, setShowSites] = useState(false);
  const [siteQuery, setSiteQuery] = useState("");
  const [newRuleOrigin, setNewRuleOrigin] = useState("");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [confirmClearAll, setConfirmClearAll] = useState(false);

  const refresh = useCallback(async () => {
    if (!isElectron) return;
    setLoading(true);
    try {
      const [storageRes, prefsRes, histRes, dlRes] = await Promise.all([
        browserGetStorageSummary(),
        browserGetPreferences(),
        browserGetHistory(),
        browserGetDownloads(),
      ]);
      if (storageRes) setSummary(storageRes);
      if (prefsRes) setPrefs(prefsRes);
      setHistoryItems(histRes);
      setDownloads(dlRes);
    } finally {
      setLoading(false);
    }
  }, [isElectron]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    setHomepageDraft(browserHomepage);
  }, [browserHomepage]);

  const homepageAutoSave = useAutoSave({
    value: homepageDraft.trim(),
    serializedKey: homepageDraft.trim(),
    baselineKey: browserHomepage.trim(),
    enabled: true,
    debounceMs: 500,
    onSave: (value) => {
      setBrowserHomepage(value);
    },
  });

  const patchPrefs = async (patch: Partial<BrowserPreferences>) => {
    setPrefs((prev) => ({ ...prev, ...patch }));
    if (!isElectron) return;
    setBusy(true);
    try {
      const updated = await browserUpdatePreferences(patch);
      if (updated) setPrefs(updated);
    } finally {
      setBusy(false);
    }
  };

  const searchEngineOptions = useMemo(
    () => [
      { value: "google", label: "Google" },
      { value: "bing", label: "Bing" },
      { value: "duckduckgo", label: "DuckDuckGo" },
      { value: "baidu", label: t("settings.browserEngineBaidu") },
    ],
    [t],
  );

  const linkTargetOptions = useMemo(
    () => [
      { value: "builtin", label: t("settings.browserTargetBuiltin") },
      { value: "system", label: t("settings.browserTargetSystem") },
    ],
    [t],
  );

  const screenshotModeOptions = useMemo(
    () => [
      { value: "always", label: t("settings.browserCommentShotAlways") },
      { value: "never", label: t("settings.browserCommentShotNever") },
    ],
    [t],
  );

  const policyOptions = useMemo(
    () => [
      { value: "allow", label: t("settings.browserPolicyAllow") },
      { value: "ask", label: t("settings.browserPolicyAsk") },
      { value: "deny", label: t("settings.browserPolicyDeny") },
    ],
    [t],
  );

  const filteredSites = useMemo(() => {
    const list = summary?.sites ?? [];
    const q = siteQuery.trim().toLowerCase();
    if (!q) return list;
    return list.filter((s) => s.domain.toLowerCase().includes(q));
  }, [siteQuery, summary?.sites]);

  const noticeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (noticeTimerRef.current !== null) {
        clearTimeout(noticeTimerRef.current);
        noticeTimerRef.current = null;
      }
    };
  }, []);

  const showNotice = (msg: string) => {
    setNotice(msg);
    if (noticeTimerRef.current !== null) clearTimeout(noticeTimerRef.current);
    noticeTimerRef.current = setTimeout(() => {
      noticeTimerRef.current = null;
      setNotice((cur) => (cur === msg ? null : cur));
    }, 2400);
  };

  const handleAddSiteRule = () => {
    const trimmed = newRuleOrigin.trim();
    if (!trimmed) return;
    const nextRules: BrowserSiteRule[] = [
      ...prefs.siteRules,
      { origin: trimmed, browse: "allow", download: "allow" },
    ];
    setNewRuleOrigin("");
    void patchPrefs({ siteRules: nextRules });
  };

  const handleUpdateSiteRule = (
    origin: string,
    field: "browse" | "download",
    value: BrowserPermissionDecision,
  ) => {
    const nextRules = prefs.siteRules.map((r) =>
      r.origin === origin ? { ...r, [field]: value } : r,
    );
    void patchPrefs({ siteRules: nextRules });
  };

  const handleRemoveSiteRule = (origin: string) => {
    const nextRules = prefs.siteRules.filter((r) => r.origin !== origin);
    void patchPrefs({ siteRules: nextRules });
  };

  if (!isElectron) {
    return (
      <div
        className="rounded-[12px] px-4 py-6 text-[13px]"
        style={{ background: "var(--pi-paper)", color: "var(--pi-ink-tertiary)" }}
      >
        {t("settings.browserDesktopOnly")}
      </div>
    );
  }

  return (
    <div className="space-y-7">
      {notice && (
        <div
          className="rounded-[10px] px-3.5 py-2 text-[12.5px]"
          style={{ background: "var(--pi-wash)", color: "var(--pi-success)" }}
        >
          {notice}
        </div>
      )}

      {/* Browser Use Master Toggle */}
      <div
        className="flex items-center justify-between gap-4 rounded-[12px] px-4 py-3.5"
        style={{ background: "var(--pi-paper)" }}
      >
        <div className="flex min-w-0 items-center gap-3">
          <IconBrowser size={20} stroke={1.65} className="shrink-0" style={{ color: "var(--pi-ink)" }} />
          <div className="min-w-0">
            <div className="text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("settings.browserUseTitle")}
            </div>
            <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("settings.browserUseDesc")}
            </div>
          </div>
        </div>
        <Switch
          checked={prefs.browserUseEnabled}
          disabled={busy}
          ariaLabel={t("settings.browserUseTitle")}
          onCheckedChange={(checked) => void patchPrefs({ browserUseEnabled: checked })}
        />
      </div>

      {/* General Section */}
      <section className="space-y-1">
        <h3 className="pb-1 text-[12px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.browserSectionGeneral")}
        </h3>

        <div className="space-y-1">
          <div className="flex flex-col justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserExternalLink")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserExternalLinkDesc")}
              </div>
            </div>
            <Select
              value={prefs.externalLinkTarget}
              onValueChange={(v) =>
                void patchPrefs({ externalLinkTarget: v as "builtin" | "system" })
              }
              options={linkTargetOptions}
              className="w-[168px]"
            />
          </div>

          <div className="flex flex-col justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserLocalLink")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserLocalLinkDesc")}
              </div>
            </div>
            <Select
              value={prefs.localLinkTarget}
              onValueChange={(v) => void patchPrefs({ localLinkTarget: v as "builtin" | "system" })}
              options={linkTargetOptions}
              className="w-[168px]"
            />
          </div>

          <div className="flex items-center justify-between gap-3 py-3">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserShowFullUrl")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserShowFullUrlDesc")}
              </div>
            </div>
            <Switch
              checked={prefs.showFullUrl}
              disabled={busy}
              ariaLabel={t("settings.browserShowFullUrl")}
              onCheckedChange={(checked) => void patchPrefs({ showFullUrl: checked })}
            />
          </div>

          <div className="flex flex-col justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserCommentShot")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserCommentShotDesc")}
              </div>
            </div>
            <Select
              value={prefs.commentScreenshotMode}
              onValueChange={(v) =>
                void patchPrefs({ commentScreenshotMode: v as "always" | "never" })
              }
              options={screenshotModeOptions}
              className="w-[168px]"
            />
          </div>

          <div className="flex flex-col justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserSearchEngine")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserSearchEngineDesc")}
              </div>
            </div>
            <Select
              value={searchEngine}
              onValueChange={(v) => setSearchEngine(v as BrowserSearchEngine)}
              options={searchEngineOptions}
              className="w-[168px]"
            />
          </div>

          <div className="space-y-2 py-3">
            <div className="flex items-center justify-between gap-2">
              <div className="min-w-0">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.browserHomepage")}
                </div>
                <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {t("settings.browserHomepageDesc")}
                </div>
              </div>
              <AutoSaveBadge status={homepageAutoSave.status} error={homepageAutoSave.error} />
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Input
                value={homepageDraft}
                onChange={(e) => setHomepageDraft(e.target.value)}
                onBlur={() => void homepageAutoSave.flush()}
                placeholder={t("settings.browserHomepagePlaceholder")}
                className="h-8.5 min-w-[220px] flex-1 text-[12.5px]"
              />
              {browserHomepage.trim() !== DEFAULT_BROWSER_HOMEPAGE && (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    setHomepageDraft(DEFAULT_BROWSER_HOMEPAGE);
                    setBrowserHomepage(DEFAULT_BROWSER_HOMEPAGE);
                    showNotice(t("settings.browserHomepageSaved"));
                  }}
                >
                  {t("settings.browserHomepageReset")}
                </Button>
              )}
            </div>
          </div>

          <div className="flex items-center justify-between gap-3 py-3">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserPersistLabel")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserPersistDesc")}
              </div>
            </div>
            <Switch
              checked={summary ? summary.persistSession : true}
              disabled={busy || !summary}
              ariaLabel={t("settings.browserPersistLabel")}
              onCheckedChange={(checked) => {
                setBusy(true);
                void browserSetPersistSession(checked)
                  .then((next) => {
                    if (next) setSummary(next);
                    showNotice(
                      checked
                        ? t("settings.browserPersistEnabled")
                        : t("settings.browserPersistDisabled"),
                    );
                  })
                  .finally(() => setBusy(false));
              }}
            />
          </div>

          {/* History management */}
          <div className="space-y-2 py-3">
            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("browser.history")}
                  {historyItems.length > 0 && (
                    <span className="ml-2 text-[11.5px] font-normal tabular-nums" style={{ color: "var(--pi-ink-tertiary)" }}>
                      · {historyItems.length}
                    </span>
                  )}
                </div>
              </div>
              <div className="flex items-center gap-1.5">
                {showHistory && historyItems.length > 0 && (
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() => {
                      void browserClearHistory().then(() => setHistoryItems([]));
                    }}
                  >
                    {t("browser.clearElementComments")}
                  </Button>
                )}
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => setShowHistory((v) => !v)}
                >
                  {t("settings.browserManage")}
                </Button>
              </div>
            </div>
            {showHistory && (
              <div
                className="max-h-[200px] space-y-1 overflow-y-auto rounded-[12px] p-2"
                style={{ background: "var(--pi-paper)" }}
              >
                {historyItems.length === 0 ? (
                  <div className="py-4 text-center text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                    {t("browser.historyEmpty")}
                  </div>
                ) : (
                  historyItems.slice(0, 50).map((item) => (
                    <div key={item.id} className="flex items-center justify-between gap-2 rounded-[8px] px-2.5 py-1.5 text-[12px]">
                      <div className="min-w-0 flex-1">
                        <div className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                          {item.title || item.url}
                        </div>
                        <div className="truncate text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                          {item.url}
                        </div>
                      </div>
                      <IconButton
                        size="sm"
                        label={t("common.delete")}
                        onClick={() => void browserDeleteHistoryItem(item.id).then(setHistoryItems)}
                      >
                        <BrandIcon name="action/delete" size={13} />
                      </IconButton>
                    </div>
                  ))
                )}
              </div>
            )}
          </div>

          {/* Saved site cookies & Clear data */}
          <div className="space-y-2 py-3">
            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                    {t("settings.browserSavedSites")}
                  </span>
                  {summary && (
                    <span className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      · {t("settings.browserCookiesTotal", { count: summary.totalCookies })}
                    </span>
                  )}
                </div>
                <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {t("settings.browserSavedSitesDesc")}
                </div>
              </div>
              <div className="flex items-center gap-1.5">
                <Button variant="secondary" size="sm" onClick={() => setShowSites((v) => !v)}>
                  {t("settings.browserManage")}
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={busy}
                  onClick={() => {
                    setBusy(true);
                    void browserClearCache()
                      .then(() => showNotice(t("settings.browserCacheCleared")))
                      .finally(() => setBusy(false));
                  }}
                >
                  {t("settings.browserClearCache")}
                </Button>
                <Button
                  variant="danger"
                  size="sm"
                  disabled={busy}
                  onClick={() => setConfirmClearAll(true)}
                >
                  {t("settings.browserClearAllBtn")}
                </Button>
              </div>
            </div>

            {showSites && (
              <div className="space-y-2 pt-1">
                <div className="flex items-center gap-2">
                  <Input
                    value={siteQuery}
                    onChange={(e) => setSiteQuery(e.target.value)}
                    placeholder={t("settings.browserSearchSites")}
                    className="h-8 flex-1 text-[12.5px]"
                  />
                  <IconButton
                    size="sm"
                    label={t("common.refresh")}
                    disabled={loading || busy}
                    onClick={() => void refresh()}
                  >
                    <BrandIcon name="action/retry" size={14} />
                  </IconButton>
                </div>
                <div
                  className="max-h-[200px] space-y-1 overflow-y-auto rounded-[12px] p-1.5"
                  style={{ background: "var(--pi-paper)" }}
                >
                  {filteredSites.length === 0 ? (
                    <div className="py-4 text-center text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {t("settings.browserEmptySites")}
                    </div>
                  ) : (
                    filteredSites.map((site) => (
                      <div
                        key={site.domain}
                        className="flex items-center justify-between gap-3 rounded-[8px] px-3 py-2"
                      >
                        <div className="flex min-w-0 items-center gap-2">
                          <BrandIcon name="system/language" size={14} style={{ color: "var(--pi-ink-tertiary)" }} />
                          <span className="truncate text-[13px] font-medium" style={{ color: "var(--pi-ink)" }}>
                            {site.domain}
                          </span>
                          <span className="shrink-0 text-[11.5px] tabular-nums" style={{ color: "var(--pi-ink-tertiary)" }}>
                            {t("settings.browserCookiesCount", { count: site.cookieCount })}
                          </span>
                        </div>
                        <Button
                          variant="ghost"
                          size="sm"
                          disabled={busy}
                          onClick={() => {
                            setBusy(true);
                            void browserClearDomainCookies(site.domain)
                              .then((next) => {
                                if (next) setSummary(next);
                                showNotice(t("settings.browserSiteCleared", { domain: site.domain }));
                              })
                              .finally(() => setBusy(false));
                          }}
                        >
                          <BrandIcon name="action/delete" size={13} />
                          <span>{t("settings.browserClearSite")}</span>
                        </Button>
                      </div>
                    ))
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      </section>

      {/* Downloads Section */}
      <section className="space-y-1">
        <h3 className="pb-1 text-[12px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.browserSectionDownloads")}
        </h3>

        <div className="space-y-1">
          <div className="flex items-center justify-between gap-3 py-3">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserDownloadDir")}
              </div>
              <div
                className="mt-0.5 truncate text-[12px]"
                style={{ color: "var(--pi-ink-tertiary)" }}
                title={prefs.downloadDir}
              >
                {prefs.downloadDir || t("settings.browserDownloadDirDefault")}
              </div>
            </div>
            <Button
              variant="secondary"
              size="sm"
              disabled={busy}
              onClick={() => {
                void pickWorkspaceDirectory(t("settings.browserDownloadDir")).then((picked) => {
                  if (picked) void patchPrefs({ downloadDir: picked });
                });
              }}
            >
              {t("settings.browserDownloadDirChange")}
            </Button>
          </div>

          <div className="flex items-center justify-between gap-3 py-3">
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserAskDownload")}
              </div>
              <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("settings.browserAskDownloadDesc")}
              </div>
            </div>
            <Switch
              checked={prefs.askBeforeDownload}
              disabled={busy}
              ariaLabel={t("settings.browserAskDownload")}
              onCheckedChange={(checked) => void patchPrefs({ askBeforeDownload: checked })}
            />
          </div>

          <div className="space-y-2 py-3">
            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.browserDownloadHistory")}
                  {downloads.length > 0 && (
                    <span className="ml-2 text-[11.5px] font-normal tabular-nums" style={{ color: "var(--pi-ink-tertiary)" }}>
                      · {downloads.length}
                    </span>
                  )}
                </div>
              </div>
              <div className="flex items-center gap-1.5">
                {showDownloads && downloads.length > 0 && (
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={() => void browserClearDownloads().then(() => setDownloads([]))}
                  >
                    {t("browser.clearElementComments")}
                  </Button>
                )}
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => setShowDownloads((v) => !v)}
                >
                  {t("settings.browserManage")}
                </Button>
              </div>
            </div>

            {showDownloads && (
              <div
                className="max-h-[180px] space-y-1 overflow-y-auto rounded-[12px] p-2"
                style={{ background: "var(--pi-paper)" }}
              >
                {downloads.length === 0 ? (
                  <div className="py-4 text-center text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                    {t("browser.downloadsEmpty")}
                  </div>
                ) : (
                  downloads.map((dl) => (
                    <div
                      key={dl.id}
                      className="flex items-center justify-between gap-2 rounded-[8px] px-2.5 py-1.5 text-[12px]"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                          {dl.filename}
                        </div>
                        <div className="text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                          {formatAttachmentSize(dl.totalBytes || dl.receivedBytes)} · {dl.state}
                        </div>
                      </div>
                      {dl.savePath && dl.state === "completed" && (
                        <IconButton
                          size="sm"
                          label={t("nav.revealFolder")}
                          onClick={() => void browserOpenDownload(dl.savePath)}
                        >
                          <BrandIcon name="file/folder_closed" size={13.5} />
                        </IconButton>
                      )}
                    </div>
                  ))
                )}
              </div>
            )}
          </div>
        </div>
      </section>

      {/* Permissions Section */}
      <section className="space-y-3">
        <h3 className="pb-1 text-[12px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.browserSectionPermissions")}
        </h3>

        <div className="flex flex-col justify-between gap-3 py-2 sm:flex-row sm:items-center">
          <div className="min-w-0">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.browserHistoryPolicy")}
            </div>
            <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("settings.browserHistoryPolicyDesc")}
            </div>
          </div>
          <Select
            value={prefs.historyAccessPolicy}
            onValueChange={(v) =>
              void patchPrefs({ historyAccessPolicy: v as BrowserPermissionDecision })
            }
            options={policyOptions}
            className="w-[152px]"
          />
        </div>

        <div className="space-y-2.5 pt-1">
          <div className="min-w-0">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.browserSiteRules")}
            </div>
            <div className="mt-0.5 text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("settings.browserSiteRulesDesc")}
            </div>
          </div>

          <form
            className="flex items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              handleAddSiteRule();
            }}
          >
            <Input
              value={newRuleOrigin}
              onChange={(e) => setNewRuleOrigin(e.target.value)}
              placeholder={t("settings.browserAddSitePlaceholder")}
              className="h-8.5 flex-1 text-[12.5px]"
            />
            <Button type="submit" variant="secondary" size="sm" disabled={!newRuleOrigin.trim()}>
              <BrandIcon name="action/add" size={13.5} />
              <span>{t("settings.browserAddSite")}</span>
            </Button>
          </form>

          <div className="overflow-hidden rounded-[12px] p-2" style={{ background: "var(--pi-paper)" }}>
            <div
              className="grid grid-cols-[1fr_124px_124px_32px] items-center gap-2 px-2.5 py-1.5 text-[11.5px] font-medium"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              <span>{t("settings.browserSiteColumn")}</span>
              <span>{t("settings.browserBrowseColumn")}</span>
              <span>{t("settings.browserDownloadColumn")}</span>
              <span />
            </div>

            <div className="grid grid-cols-[1fr_124px_124px_32px] items-center gap-2 rounded-[8px] px-2.5 py-2">
              <span className="text-[13px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.browserDefaultRow")}
              </span>
              <Select
                size="sm"
                value={prefs.defaultBrowsePolicy}
                onValueChange={(v) =>
                  void patchPrefs({ defaultBrowsePolicy: v as BrowserPermissionDecision })
                }
                options={policyOptions}
              />
              <Select
                size="sm"
                value={prefs.defaultDownloadPolicy}
                onValueChange={(v) =>
                  void patchPrefs({ defaultDownloadPolicy: v as BrowserPermissionDecision })
                }
                options={policyOptions}
              />
              <span />
            </div>

            {prefs.siteRules.map((rule) => (
              <div
                key={rule.origin}
                className="grid grid-cols-[1fr_124px_124px_32px] items-center gap-2 rounded-[8px] px-2.5 py-2"
              >
                <span
                  className="truncate text-[12.5px] font-medium"
                  style={{ color: "var(--pi-ink)", fontFamily: "var(--pi-font-mono)" }}
                  title={rule.origin}
                >
                  {rule.origin}
                </span>
                <Select
                  size="sm"
                  value={rule.browse}
                  onValueChange={(v) =>
                    handleUpdateSiteRule(rule.origin, "browse", v as BrowserPermissionDecision)
                  }
                  options={policyOptions}
                />
                <Select
                  size="sm"
                  value={rule.download}
                  onValueChange={(v) =>
                    handleUpdateSiteRule(rule.origin, "download", v as BrowserPermissionDecision)
                  }
                  options={policyOptions}
                />
                <IconButton
                  size="sm"
                  label={t("common.delete")}
                  onClick={() => handleRemoveSiteRule(rule.origin)}
                >
                  <BrandIcon name="action/delete" size={13} />
                </IconButton>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Developer Mode Section */}
      <section className="space-y-1">
        <h3 className="pb-1 text-[12px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.browserSectionDev")}
        </h3>

        <div className="flex items-start justify-between gap-4 py-3">
          <div className="min-w-0 space-y-1">
            <div
              className="inline-flex items-center gap-1 text-[11.5px] font-medium"
              style={{ color: "var(--pi-warning)" }}
            >
              <IconAlertTriangle size={13} stroke={1.8} />
              <span>{t("settings.browserCdpRisk")}</span>
            </div>
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.browserCdpTitle")}
            </div>
            <div className="text-[12px] leading-[1.5]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("settings.browserCdpDesc")}
            </div>
          </div>
          <Switch
            checked={prefs.cdpEnabled}
            disabled={busy}
            ariaLabel={t("settings.browserCdpTitle")}
            onCheckedChange={(checked) => void patchPrefs({ cdpEnabled: checked })}
          />
        </div>
      </section>

      <ConfirmDialog
        open={confirmClearAll}
        onOpenChange={setConfirmClearAll}
        title={t("settings.browserClearAllConfirmTitle")}
        description={t("settings.browserClearAllConfirmDesc")}
        confirmLabel={t("settings.browserClearAllBtn")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          setConfirmClearAll(false);
          setBusy(true);
          void Promise.all([browserClearAllData(), browserClearHistory(), browserClearDownloads()])
            .then(([next]) => {
              if (next) setSummary(next);
              setHistoryItems([]);
              setDownloads([]);
              showNotice(t("settings.browserAllCleared"));
            })
            .finally(() => setBusy(false));
        }}
      />
    </div>
  );
}
