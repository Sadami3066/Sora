import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { IconFolderPlus } from "@tabler/icons-react";
import type { HostDeviceFsRootDto, HostWorkspaceFileEntryDto } from "../../api/types";
import { useI18n } from "../../i18n";
import { joinDevicePath, normalizeDevicePath, parentDevicePath, parseDeviceBreadcrumbs } from "../../lib/devicePath";
import { pickWorkspaceDirectory } from "../../platform/bridge";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, Dialog, Input, Select } from "../../ui";
import { BrandIcon, DevicePlatformIcon } from "./BrandAssets";

const LOCAL_SENTINEL = "__local__";

export function DeviceFolderPickerDialog({
  open,
  onOpenChange,
  title,
  initialDeviceId,
  initialPath,
  lockedDeviceId,
  allowUnset = false,
  onSelect,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title?: string;
  initialDeviceId?: string | null;
  initialPath?: string | null;
  lockedDeviceId?: string | null;
  allowUnset?: boolean;
  onSelect: (result: { deviceId: string; path: string } | null) => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const isElectron = Boolean(desktopEnv?.isElectron);
  const bots = useBotStore((s) => s.bots);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const hostSettings = useSettingsStore((s) => s.hostSettings);

  const localBot = bots.find((b) => !b.isRemote);
  const localDeviceId = localBot?.deviceId || relayStatus?.deviceId || "";
  const localDeviceName =
    localBot?.deviceName || hostSettings?.deviceName || t("files.deviceLocal");

  const deviceOptions = useMemo(() => {
    const opts: Array<{
      value: string;
      label: string;
      deviceId: string;
      platform?: string | null;
      capabilities?: string[] | null;
    }> = [
      {
        value: LOCAL_SENTINEL,
        label: localDeviceName,
        deviceId: localDeviceId,
        platform: desktopEnv?.platform,
      },
    ];
    for (const d of relayDevices) {
      if (d.deviceId === localDeviceId) continue;
      if (!d.online || !d.capabilities.includes("device-fs")) continue;
      opts.push({
        value: d.deviceId,
        label: d.name || d.deviceId,
        deviceId: d.deviceId,
        platform: d.platform,
        capabilities: d.capabilities,
      });
    }
    return opts;
  }, [desktopEnv?.platform, localDeviceId, localDeviceName, relayDevices]);

  const [selectedDeviceVal, setSelectedDeviceVal] = useState(LOCAL_SENTINEL);
  const [resolvedDeviceId, setResolvedDeviceId] = useState(localDeviceId);
  const [roots, setRoots] = useState<HostDeviceFsRootDto[]>([]);
  const [currentPath, setCurrentPath] = useState("");
  const [entries, setEntries] = useState<HostWorkspaceFileEntryDto[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [mkdirOpen, setMkdirOpen] = useState(false);
  const [mkdirName, setMkdirName] = useState("");
  const [creatingDir, setCreatingDir] = useState(false);

  const apiDeviceId = selectedDeviceVal === LOCAL_SENTINEL ? "local" : selectedDeviceVal;
  const requestSeqRef = useRef(0);
  const wasOpenRef = useRef(false);

  const loadDirectory = useCallback(
    async (targetPath: string, deviceArg: string) => {
      if (!client) return;
      const seq = ++requestSeqRef.current;
      setLoading(true);
      setError(null);
      try {
        const res = await client.listFs("", targetPath, deviceArg);
        if (requestSeqRef.current !== seq) return;
        setCurrentPath(normalizeDevicePath(res.path || targetPath));
        setEntries(res.entries.filter((entry) => entry.isDirectory));
      } catch (err) {
        if (requestSeqRef.current !== seq) return;
        setError(err instanceof Error ? err.message : String(err));
      } finally {
        if (requestSeqRef.current === seq) {
          setLoading(false);
        }
      }
    },
    [client],
  );

  const loadDeviceRootsAndInitialDir = useCallback(
    async (deviceVal: string, preferredPath?: string | null) => {
      if (!client) return;
      const seq = ++requestSeqRef.current;
      const deviceArg = deviceVal === LOCAL_SENTINEL ? "local" : deviceVal;
      setRoots([]);
      setCurrentPath("");
      setEntries([]);
      setResolvedDeviceId("");
      setLoading(true);
      setError(null);
      try {
        const rootResp = await client.getFsRoots(deviceArg);
        if (requestSeqRef.current !== seq) return;
        setResolvedDeviceId(
          rootResp.deviceId || (deviceVal === LOCAL_SENTINEL ? localDeviceId : deviceVal) || "local",
        );
        setRoots(rootResp.roots);
        const firstRootPath = normalizeDevicePath(rootResp.roots[0]?.path || "");
        const trimmedPreferred = normalizeDevicePath((preferredPath && preferredPath.trim()) || "");
        const startPath = trimmedPreferred || firstRootPath;
        if (startPath) {
          let listResp;
          try {
            listResp = await client.listFs("", startPath, deviceArg);
          } catch (listErr) {
            if (requestSeqRef.current !== seq) return;
            if (trimmedPreferred && firstRootPath && trimmedPreferred !== firstRootPath) {
              listResp = await client.listFs("", firstRootPath, deviceArg);
            } else {
              throw listErr;
            }
          }
          if (requestSeqRef.current !== seq) return;
          setCurrentPath(normalizeDevicePath(listResp.path || listResp.root || startPath));
          setEntries(listResp.entries.filter((entry) => entry.isDirectory));
        }
      } catch (err) {
        if (requestSeqRef.current !== seq) return;
        setError(err instanceof Error ? err.message : String(err));
        setRoots([]);
        setCurrentPath("");
        setEntries([]);
      } finally {
        if (requestSeqRef.current === seq) {
          setLoading(false);
        }
      }
    },
    [client, localDeviceId],
  );

  useEffect(() => {
    if (!open) {
      wasOpenRef.current = false;
      requestSeqRef.current += 1;
      return;
    }
    if (wasOpenRef.current) return;
    wasOpenRef.current = true;
    setMkdirOpen(false);
    setMkdirName("");
    const preferredDeviceId = lockedDeviceId ?? initialDeviceId;
    const initVal =
      preferredDeviceId &&
      preferredDeviceId !== "local" &&
      preferredDeviceId !== localDeviceId &&
      deviceOptions.some((opt) => opt.value === preferredDeviceId)
        ? preferredDeviceId
        : LOCAL_SENTINEL;
    setSelectedDeviceVal(initVal);
    const sameInitialDevice =
      (initVal === LOCAL_SENTINEL &&
        (!preferredDeviceId || preferredDeviceId === "local" || preferredDeviceId === localDeviceId)) ||
      initVal === preferredDeviceId;
    void loadDeviceRootsAndInitialDir(initVal, sameInitialDevice ? initialPath : undefined);
  }, [deviceOptions, initialDeviceId, initialPath, loadDeviceRootsAndInitialDir, localDeviceId, lockedDeviceId, open]);

  const handleDeviceChange = (nextVal: string) => {
    setSelectedDeviceVal(nextVal);
    setMkdirOpen(false);
    setMkdirName("");
    void loadDeviceRootsAndInitialDir(nextVal, undefined);
  };

  const handleCreateFolder = async (e: React.FormEvent) => {
    e.preventDefault();
    const clean = mkdirName.trim();
    if (!client || !clean || !currentPath) return;
    setCreatingDir(true);
    setError(null);
    try {
      const target = joinDevicePath(currentPath, clean);
      await client.mkdirFs("", target, apiDeviceId);
      setMkdirName("");
      setMkdirOpen(false);
      await loadDirectory(target, apiDeviceId);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setCreatingDir(false);
    }
  };

  const handleOsPick = async () => {
    const picked = await pickWorkspaceDirectory(title || t("files.chooseFolderTitle"));
    if (!picked) return;
    onSelect({
      deviceId: resolvedDeviceId || localDeviceId || "local",
      path: normalizeDevicePath(picked),
    });
    onOpenChange(false);
  };

  const breadcrumbs = useMemo(() => parseDeviceBreadcrumbs(currentPath), [currentPath]);
  const parentPath = useMemo(() => parentDevicePath(currentPath), [currentPath]);

  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title={title || t("files.chooseFolderTitle")}
      maxWidthClass="max-w-[540px]"
    >
      <div className="space-y-3">
        <div className="flex flex-wrap items-center gap-2">
          {!lockedDeviceId && (
            <div className="min-w-[180px] flex-1">
              <Select
                value={selectedDeviceVal}
                onValueChange={handleDeviceChange}
                ariaLabel={t("files.deviceLabel")}
                options={deviceOptions.map((opt) => ({
                  value: opt.value,
                  label: opt.label,
                  leading: (
                    <DevicePlatformIcon
                      platform={opt.platform}
                      capabilities={opt.capabilities}
                      size={13.5}
                    />
                  ),
                }))}
              />
            </div>
          )}
          <Button
            type="button"
            variant="secondary"
            size="sm"
            disabled={!currentPath || loading}
            onClick={() => {
              setMkdirOpen((v) => !v);
              setError(null);
            }}
          >
            <IconFolderPlus size={14} stroke={1.7} />
            <span>{t("files.newFolder")}</span>
          </Button>
          {isElectron && selectedDeviceVal === LOCAL_SENTINEL && (
            <Button type="button" variant="secondary" size="sm" onClick={() => void handleOsPick()}>
              <span>{t("files.useOsPicker")}</span>
            </Button>
          )}
        </div>

        {roots.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {roots.map((root) => {
              const active = normalizeDevicePath(root.path) === currentPath;
              return (
                <button
                  key={`${root.id}:${root.path}`}
                  type="button"
                  onClick={() => void loadDirectory(root.path, apiDeviceId)}
                  className="rounded-[7px] px-2.5 py-1 text-[12px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{
                    background: active ? "var(--pi-accent-soft)" : "var(--pi-surface)",
                    color: active ? "var(--pi-accent)" : "var(--pi-ink-secondary)",
                    border: active
                      ? "1px solid var(--pi-accent)"
                      : "0.5px solid var(--pi-hairline)",
                  }}
                >
                  {root.label}
                </button>
              );
            })}
          </div>
        )}

        <div
          className="flex items-center gap-1 overflow-x-auto rounded-[8px] px-2 py-1.5 text-[12px]"
          style={{
            background: "var(--pi-surface)",
            border: "0.5px solid var(--pi-hairline)",
          }}
        >
          <button
            type="button"
            disabled={!parentPath || loading}
            onClick={() => parentPath && void loadDirectory(parentPath, apiDeviceId)}
            title={t("files.parentFolder")}
            aria-label={t("files.parentFolder")}
            className="flex h-6 w-6 shrink-0 items-center justify-center rounded-[6px] transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-35"
            style={{ color: "var(--pi-ink-secondary)" }}
          >
            <BrandIcon name="navigation/arrow_up" size={13.5} />
          </button>
          <div className="flex min-w-0 flex-1 items-center gap-0.5 overflow-x-auto">
            {breadcrumbs.map((crumb, i) => {
              const isLast = i === breadcrumbs.length - 1;
              return (
                <div key={crumb.path} className="flex shrink-0 items-center gap-0.5">
                  {i > 0 && (
                    <BrandIcon
                      name="navigation/chevron_right"
                      size={11}
                      style={{ color: "var(--pi-ink-tertiary)" }}
                    />
                  )}
                  <button
                    type="button"
                    onClick={() => void loadDirectory(crumb.path, apiDeviceId)}
                    className="rounded px-1.5 py-0.5 transition-colors hover:bg-[var(--pi-hover)]"
                    style={{
                      color: isLast ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                      fontWeight: isLast ? 550 : 400,
                      fontFamily: "var(--pi-font-mono)",
                    }}
                  >
                    {crumb.label}
                  </button>
                </div>
              );
            })}
          </div>
        </div>

        {mkdirOpen && (
          <form onSubmit={(e) => void handleCreateFolder(e)} className="flex items-center gap-2">
            <Input
              autoFocus
              value={mkdirName}
              onChange={(e) => setMkdirName(e.target.value)}
              placeholder={t("files.newFolderName")}
              className="h-8 flex-1 text-[12.5px]"
            />
            <Button type="submit" size="sm" variant="primary" disabled={!mkdirName.trim() || creatingDir}>
              {t("common.confirm")}
            </Button>
          </form>
        )}

        <div
          className="h-[240px] overflow-y-auto rounded-[10px] p-1.5"
          style={{
            background: "var(--pi-surface)",
            border: "0.5px solid var(--pi-hairline)",
          }}
        >
          {loading ? (
            <div className="flex h-full items-center justify-center text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("common.loading")}
            </div>
          ) : entries.length === 0 ? (
            <div className="flex h-full items-center justify-center text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("files.emptyFolders")}
            </div>
          ) : (
            <div className="space-y-0.5">
              {entries.map((entry) => {
                const nextPath = entry.path.startsWith("/") || /^[A-Za-z]:[/\\]/.test(entry.path)
                  ? normalizeDevicePath(entry.path)
                  : joinDevicePath(currentPath, entry.name);
                return (
                  <button
                    key={nextPath}
                    type="button"
                    onClick={() => void loadDirectory(nextPath, apiDeviceId)}
                    className="flex w-full items-center gap-2 rounded-[7px] px-2.5 py-1.5 text-left text-[13px] transition-colors hover:bg-[var(--pi-hover)]"
                    style={{ color: "var(--pi-ink)" }}
                  >
                    <BrandIcon name="file/folder_closed" size={15} style={{ color: "var(--pi-accent)" }} />
                    <span className="min-w-0 flex-1 truncate">{entry.name}</span>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        {error && (
          <div className="text-[12px]" style={{ color: "var(--pi-danger)" }}>
            {error}
          </div>
        )}

        <div className="flex items-center justify-between gap-2 pt-1">
          <div>
            {allowUnset && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => {
                  onSelect(null);
                  onOpenChange(false);
                }}
              >
                {t("files.defaultFolder")}
              </Button>
            )}
          </div>
          <div className="flex items-center gap-2">
            <Button type="button" variant="secondary" size="sm" onClick={() => onOpenChange(false)}>
              {t("common.cancel")}
            </Button>
            <Button
              type="button"
              variant="primary"
              size="sm"
              disabled={!currentPath || loading || Boolean(error)}
              onClick={() => {
                onSelect({
                  deviceId:
                    resolvedDeviceId ||
                    (selectedDeviceVal === LOCAL_SENTINEL ? localDeviceId : selectedDeviceVal) ||
                    "local",
                  path: currentPath,
                });
                onOpenChange(false);
              }}
            >
              {t("files.chooseCurrentFolder")}
            </Button>
          </div>
        </div>
      </div>
    </Dialog>
  );
}
