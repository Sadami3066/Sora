import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { IconFolderPlus, IconMessageForward, IconUpload } from "@tabler/icons-react";
import { classifyAttachmentKind, formatAttachmentSize } from "../api/mappers";
import { HostApiError } from "../api/hostClient";
import type { HostGitStatusResponse, HostWorkspaceFileEntryDto } from "../api/types";
import { BrandIcon, DevicePlatformIcon } from "../features/shared/BrandAssets";
import { useI18n } from "../i18n";
import { revealInFileManager } from "../platform/bridge";
import { useBotStore } from "../stores/botStore";
import { useConnectionStore } from "../stores/connectionStore";
import { useGroupStore } from "../stores/groupStore";
import { useSessionStore } from "../stores/sessionStore";
import { useSettingsStore } from "../stores/settingsStore";
import { SUPER_SESSION_ID, useSuperStore } from "../stores/superStore";
import { useWorkbenchStore } from "../stores/workbenchStore";
import {
  Button,
  ConfirmDialog,
  ContextMenu,
  ContextMenuItem,
  ContextMenuSeparator,
  Dialog,
  IconButton,
  Input,
} from "../ui";
import type { WorkbenchPanelContext } from "./registry";

function fileToBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      const result = typeof reader.result === "string" ? reader.result : "";
      const comma = result.indexOf(",");
      resolve(comma >= 0 ? result.slice(comma + 1) : "");
    };
    reader.onerror = () => reject(new Error("Read failed"));
    reader.readAsDataURL(file);
  });
}

function EntryIcon({ entry }: { entry: HostWorkspaceFileEntryDto }) {
  if (entry.isDirectory) {
    return <BrandIcon name="file/folder_closed" size={15} style={{ color: "var(--pi-accent)" }} />;
  }
  const kind = classifyAttachmentKind("", entry.name);
  if (kind === "image") {
    return <BrandIcon name="file/image" size={15} style={{ color: "var(--pi-ink-secondary)" }} />;
  }
  if (kind === "text") {
    return <BrandIcon name="file/code" size={15} style={{ color: "var(--pi-ink-secondary)" }} />;
  }
  return <BrandIcon name="file/plain" size={15} style={{ color: "var(--pi-ink-tertiary)" }} />;
}

export default function FilesPanel({
  context,
  openFilesCount = 0,
  onOpenEditor,
}: {
  context: WorkbenchPanelContext;
  openFilesCount?: number;
  onOpenEditor?: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const isElectron = Boolean(desktopEnv?.isElectron);
  const bots = useBotStore((s) => s.bots);
  const groups = useGroupStore((s) => s.groups);
  const selectedGroupId = useGroupStore((s) => s.selectedGroupId);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const openFileInPreview = useWorkbenchStore((s) => s.openFileInPreview);
  const currentPath = useWorkbenchStore((s) => s.filesCurrentPath);
  const setCurrentPath = useWorkbenchStore((s) => s.setFilesCurrentPath);

  const activeBotId = useSessionStore((s) => s.activeBotId) || context.botId || "";
  const isGroupView = context.activeView === "group" || context.botId.startsWith("group:");
  const activeGroupId = isGroupView
    ? (context.botId.startsWith("group:") ? context.botId.slice("group:".length) : selectedGroupId || "")
    : "";
  const activeGroup = useMemo(
    () => (activeGroupId ? groups.find((g) => g.id === activeGroupId) ?? null : null),
    [activeGroupId, groups],
  );
  const targetWorkspaceId = isGroupView
    ? (activeGroupId ? `group:${activeGroupId}` : "")
    : context.activeView === "super"
      ? "home"
      : activeBotId || "home";
  const activeBot = useMemo(
    () => (isGroupView ? null : bots.find((b) => b.id === targetWorkspaceId) ?? null),
    [bots, isGroupView, targetWorkspaceId],
  );

  const localBot = bots.find((b) => !b.isRemote);
  const localDeviceId = localBot?.deviceId || relayStatus?.deviceId || "";
  const groupMissingWorkingDir = Boolean(isGroupView && activeGroup && !activeGroup.workingDir);
  const effectiveDeviceId = isGroupView
    ? activeGroup?.workingDir?.deviceId ?? ""
    : activeBot?.deviceId ?? "";
  const isRemoteTarget = Boolean(
    effectiveDeviceId &&
      effectiveDeviceId !== "local" &&
      effectiveDeviceId !== localDeviceId,
  );
  const canBrowseWorkspace = Boolean(targetWorkspaceId && !groupMissingWorkingDir);

  const activeDeviceMeta = useMemo(() => {
    if (!isRemoteTarget) {
      return {
        label: localBot?.deviceName || hostSettings?.deviceName || t("files.deviceLocal"),
        platform: desktopEnv?.platform,
        capabilities: undefined,
      };
    }
    const relay = relayDevices.find((d) => d.deviceId === effectiveDeviceId);
    return {
      label: relay?.name || activeBot?.deviceName || effectiveDeviceId,
      platform: relay?.platform,
      capabilities: relay?.capabilities ?? activeBot?.capabilities,
    };
  }, [
    activeBot?.capabilities,
    activeBot?.deviceName,
    desktopEnv?.platform,
    effectiveDeviceId,
    hostSettings?.deviceName,
    isRemoteTarget,
    localBot?.deviceName,
    relayDevices,
    t,
  ]);

  const composerTargetKey =
    context.activeView === "super"
      ? SUPER_SESSION_ID
      : isGroupView && activeGroupId
        ? `group:${activeGroupId}`
        : activeBotId;
  const setComposerText = useSessionStore((s) => s.setComposerText);

  const [rootLabel, setRootLabel] = useState("");
  const [entries, setEntries] = useState<HostWorkspaceFileEntryDto[]>([]);
  const [gitStatus, setGitStatus] = useState<HostGitStatusResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState("");
  const [searchEntries, setSearchEntries] = useState<HostWorkspaceFileEntryDto[] | null>(null);

  const [mkdirOpen, setMkdirOpen] = useState(false);
  const [mkdirDraft, setMkdirDraft] = useState("");
  const [newFileOpen, setNewFileOpen] = useState(false);
  const [newFileDraft, setNewFileDraft] = useState("");
  const [renameTarget, setRenameTarget] = useState<HostWorkspaceFileEntryDto | null>(null);
  const [renameDraft, setRenameDraft] = useState("");
  const [deleteTarget, setDeleteTarget] = useState<HostWorkspaceFileEntryDto | null>(null);
  const [overwriteQueue, setOverwriteQueue] = useState<
    Array<{ rel: string; name: string; dataBase64: string }>
  >([]);
  const [modalError, setModalError] = useState<string | null>(null);

  const uploadInputRef = useRef<HTMLInputElement | null>(null);
  const loadSeqRef = useRef(0);

  const displayRootPath =
    rootLabel ||
    (isGroupView
      ? activeGroup?.workingDir?.path || ""
      : activeBot?.cwd || "");

  const loadDir = useCallback(
    async (relPath: string) => {
      if (!client || !canBrowseWorkspace || !targetWorkspaceId) {
        setEntries([]);
        setCurrentPath("");
        setRootLabel("");
        setGitStatus(null);
        return;
      }
      const seq = ++loadSeqRef.current;
      setLoading(true);
      setError(null);
      try {
        const res = await client.listBotFiles(targetWorkspaceId, relPath);
        if (loadSeqRef.current !== seq) return;
        setEntries(res.entries);
        setCurrentPath(res.path);
        setRootLabel(res.root || "");
        if (isRemoteTarget) {
          setGitStatus(null);
        } else {
          void client
            .getBotGitStatus(targetWorkspaceId)
            .then((st) => {
              if (loadSeqRef.current === seq) setGitStatus(st);
            })
            .catch(() => {
              if (loadSeqRef.current === seq) setGitStatus(null);
            });
        }
      } catch (err) {
        if (loadSeqRef.current !== seq) return;
        if (relPath) {
          setCurrentPath("");
          void loadDir("");
          return;
        }
        setError(err instanceof Error ? err.message : "Failed to load files");
      } finally {
        if (loadSeqRef.current === seq) {
          setLoading(false);
        }
      }
    },
    [canBrowseWorkspace, client, isRemoteTarget, setCurrentPath, targetWorkspaceId],
  );

  const targetReloadKey = `${targetWorkspaceId}:${activeGroup?.workingDir?.deviceId ?? ""}:${activeGroup?.workingDir?.path ?? ""}:${activeBot?.customCwd ?? ""}`;

  useEffect(() => {
    setQuery("");
    setSearchEntries(null);
    setGitStatus(null);
    setRootLabel("");
    void loadDir(useWorkbenchStore.getState().filesCurrentPath);
  }, [targetReloadKey, loadDir]);

  useEffect(() => {
    const trimmed = query.trim();
    if (!trimmed || !client || !canBrowseWorkspace || !targetWorkspaceId) {
      setSearchEntries(null);
      return undefined;
    }
    let cancelled = false;
    const timer = setTimeout(() => {
      void client
        .searchBotFiles(targetWorkspaceId, trimmed, currentPath)
        .then((res) => {
          if (!cancelled) setSearchEntries(res.entries);
        })
        .catch(() => {
          if (!cancelled) setSearchEntries([]);
        });
    }, 250);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [canBrowseWorkspace, client, currentPath, query, targetWorkspaceId]);

  const segments = currentPath ? currentPath.split("/").filter(Boolean) : [];
  const visibleEntries = searchEntries ?? entries;

  const handleOpenEntry = (entry: HostWorkspaceFileEntryDto) => {
    if (entry.isDirectory) {
      setQuery("");
      setSearchEntries(null);
      void loadDir(entry.path);
      return;
    }
    if (!targetWorkspaceId) return;
    openFileInPreview({
      source: "workspace",
      botId: targetWorkspaceId,
      path: entry.path,
      name: entry.name,
    });
  };

  const handleInsertToChat = (entry: HostWorkspaceFileEntryDto) => {
    if (!composerTargetKey) return;
    const token = `@${entry.path}`;
    if (composerTargetKey === SUPER_SESSION_ID) {
      const current = useSuperStore.getState().composerText;
      const next = current ? `${current.trimEnd()} ${token} ` : `${token} `;
      useSuperStore.getState().setComposerText(next);
      useSessionStore.getState().requestComposerFocus();
      return;
    }
    const current = useSessionStore.getState().composerTextBySession[composerTargetKey] ?? "";
    const next = current ? `${current.trimEnd()} ${token} ` : `${token} `;
    setComposerText(composerTargetKey, next);
    useSessionStore.getState().requestComposerFocus();
  };

  const uploadEntries = async (
    items: Array<{ rel: string; name: string; dataBase64: string }>,
    allowOverwriteFirst = false,
  ) => {
    if (!client || !canBrowseWorkspace || !targetWorkspaceId) return;
    setError(null);
    let idx = 0;
    try {
      for (; idx < items.length; idx++) {
        const item = items[idx]!;
        const overwrite = idx === 0 ? allowOverwriteFirst : false;
        try {
          await client.uploadBotFile(targetWorkspaceId, {
            path: item.rel,
            dataBase64: item.dataBase64,
            overwrite,
          });
        } catch (err) {
          if (!overwrite && err instanceof HostApiError && err.status === 409) {
            setOverwriteQueue(items.slice(idx));
            await loadDir(currentPath);
            return;
          }
          throw err;
        }
      }
      await loadDir(currentPath);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Upload failed");
    }
  };

  const handleUploadFiles = async (files: FileList | null) => {
    if (!client || !files || files.length === 0) return;
    setError(null);
    try {
      const prepared: Array<{ rel: string; name: string; dataBase64: string }> = [];
      for (const file of Array.from(files)) {
        const dataBase64 = await fileToBase64(file);
        const rel = currentPath ? `${currentPath}/${file.name}` : file.name;
        prepared.push({ rel, name: file.name, dataBase64 });
      }
      await uploadEntries(prepared, false);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Upload failed");
    }
  };

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div
        className="shrink-0 space-y-2 px-3 py-2.5"
        style={{ borderBottom: "0.5px solid var(--pi-hairline)" }}
      >
        <div className="flex items-center justify-between gap-2">
          <div
            title={displayRootPath || activeGroup?.name || activeBot?.name || ""}
            className="flex min-w-0 flex-1 items-center gap-1.5 rounded-[7px] px-2 py-1 text-left text-[11.5px]"
            style={{
              background: "var(--pi-surface)",
              color: "var(--pi-ink-secondary)",
              border: "0.5px solid var(--pi-hairline)",
              fontFamily: "var(--pi-font-mono)",
            }}
          >
            <DevicePlatformIcon
              platform={activeDeviceMeta.platform}
              capabilities={activeDeviceMeta.capabilities}
              size={13.5}
              className="shrink-0"
            />
            {isRemoteTarget && (
              <span
                className="shrink-0 font-sans text-[11px] font-medium"
                style={{ color: "var(--pi-accent)" }}
              >
                {activeDeviceMeta.label}
              </span>
            )}
            <span className="truncate">
              {displayRootPath || (groupMissingWorkingDir ? t("group.workingDirNone") : t("files.root"))}
            </span>
          </div>

          {gitStatus?.isGitRepo && (
            <span
              className="inline-flex shrink-0 items-center gap-1 rounded-[6px] px-2 py-0.5 text-[11px]"
              style={{
                background: "var(--pi-wash)",
                color: "var(--pi-ink-secondary)",
                fontFamily: "var(--pi-font-mono)",
              }}
            >
              <BrandIcon name="system/git_branch" size={11.5} />
              <span>{gitStatus.branch || "HEAD"}</span>
              {gitStatus.files.length > 0 && (
                <span style={{ color: "var(--pi-accent)" }}>({gitStatus.files.length})</span>
              )}
            </span>
          )}
        </div>

        <div className="flex items-center gap-1.5">
          <div className="relative min-w-0 flex-1">
            <BrandIcon
              name="action/search"
              size={13.5}
              className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2"
              style={{ color: "var(--pi-ink-tertiary)" }}
            />
            <Input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              disabled={!canBrowseWorkspace}
              placeholder={t("files.searchPlaceholder")}
              className="h-8 pl-8 text-[12.5px]"
            />
          </div>

          <IconButton
            size="sm"
            label={t("files.newFile")}
            disabled={!canBrowseWorkspace}
            onClick={() => setNewFileOpen(true)}
          >
            <BrandIcon name="action/add" size={15} />
          </IconButton>

          <IconButton
            size="sm"
            label={t("files.newFolder")}
            disabled={!canBrowseWorkspace}
            onClick={() => setMkdirOpen(true)}
          >
            <IconFolderPlus size={15} stroke={1.7} />
          </IconButton>

          <IconButton
            size="sm"
            label={t("files.upload")}
            disabled={!canBrowseWorkspace}
            onClick={() => uploadInputRef.current?.click()}
          >
            <IconUpload size={15} stroke={1.7} />
          </IconButton>

          {isElectron && !isRemoteTarget && canBrowseWorkspace && displayRootPath && (
            <IconButton
              size="sm"
              label={t("wb.revealDir")}
              onClick={() => void revealInFileManager(displayRootPath)}
            >
              <BrandIcon name="file/folder_open" size={15} />
            </IconButton>
          )}

          <IconButton
            size="sm"
            label={t("common.refresh")}
            disabled={!canBrowseWorkspace}
            onClick={() => void loadDir(currentPath)}
          >
            <BrandIcon name="action/retry" size={14.5} />
          </IconButton>
        </div>

        <input
          ref={uploadInputRef}
          type="file"
          multiple
          className="hidden"
          onChange={(e) => {
            void handleUploadFiles(e.target.files);
            e.target.value = "";
          }}
        />

        <div className="flex items-center justify-between gap-2">
          <div className="flex min-w-0 flex-1 items-center gap-1 overflow-x-auto text-[11.5px]">
            <button
              type="button"
              disabled={!canBrowseWorkspace}
              onClick={() => void loadDir("")}
              className="shrink-0 rounded px-1.5 py-0.5 font-medium transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-50"
              style={{ color: segments.length === 0 ? "var(--pi-ink)" : "var(--pi-ink-tertiary)" }}
            >
              {t("files.root")}
            </button>
            {segments.map((seg, i) => {
              const targetPath = segments.slice(0, i + 1).join("/");
              const isLast = i === segments.length - 1;
              return (
                <div key={targetPath} className="flex shrink-0 items-center gap-1">
                  <BrandIcon name="navigation/chevron_right" size={11} style={{ color: "var(--pi-ink-tertiary)" }} />
                  <button
                    type="button"
                    onClick={() => void loadDir(targetPath)}
                    className="rounded px-1.5 py-0.5 transition-colors hover:bg-[var(--pi-hover)]"
                    style={{
                      color: isLast ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                      fontWeight: isLast ? 550 : 400,
                    }}
                  >
                    {seg}
                  </button>
                </div>
              );
            })}
          </div>

          {openFilesCount > 0 && onOpenEditor && (
            <button
              type="button"
              onClick={onOpenEditor}
              className="flex shrink-0 items-center gap-1 rounded-[7px] px-2 py-0.5 text-[11px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
              style={{
                background: "var(--pi-surface)",
                color: "var(--pi-accent)",
                border: "0.5px solid var(--pi-hairline)",
              }}
            >
              <span>{t("wb.openTabsCount", { count: openFilesCount })}</span>
              <BrandIcon name="navigation/chevron_right" size={10} />
            </button>
          )}
        </div>
      </div>

      {error && (
        <div className="px-3 pt-2 text-[12px]" style={{ color: "var(--pi-danger)" }}>
          {error}
        </div>
      )}

      <div className="min-h-0 flex-1 overflow-y-auto px-2 py-1.5">
        {groupMissingWorkingDir ? (
          <div className="px-4 py-10 text-center text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
            {t("files.groupNoWorkingDir")}
          </div>
        ) : loading && visibleEntries.length === 0 ? (
          <div className="py-10 text-center text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
            {t("common.loading")}
          </div>
        ) : visibleEntries.length === 0 ? (
          <div className="py-10 text-center text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
            {query.trim() ? t("files.searchEmpty") : t("files.empty")}
          </div>
        ) : (
          <div className="space-y-0.5">
            {visibleEntries.map((entry) => (
              <ContextMenu
                key={entry.path}
                trigger={
                  <div className="group flex h-[32px] items-center gap-1.5 rounded-[8px] px-2 transition-colors hover:bg-[var(--pi-hover)]">
                    <button
                      type="button"
                      onClick={() => handleOpenEntry(entry)}
                      className="flex min-w-0 flex-1 items-center gap-2 text-left"
                    >
                      <EntryIcon entry={entry} />
                      <span
                        className="min-w-0 flex-1 truncate text-[12.5px]"
                        style={{ color: "var(--pi-ink)" }}
                      >
                        {searchEntries ? entry.path : entry.name}
                      </span>
                    </button>

                    <div className="relative flex h-6 w-[108px] shrink-0 items-center justify-end">
                      {!entry.isDirectory && (
                        <span
                          className="pointer-events-none text-[11px] tabular-nums transition-opacity duration-150 group-hover:opacity-0"
                          style={{ color: "var(--pi-ink-tertiary)" }}
                        >
                          {formatAttachmentSize(entry.sizeBytes)}
                        </span>
                      )}

                      <div className="absolute right-0 flex items-center gap-0.5 opacity-0 transition-opacity duration-150 group-hover:opacity-100">
                        <IconButton
                          size="sm"
                          label={t("files.insertPath")}
                          onClick={() => handleInsertToChat(entry)}
                        >
                          <IconMessageForward size={13.5} stroke={1.7} />
                        </IconButton>
                        <IconButton
                          size="sm"
                          label={t("files.copyPath")}
                          onClick={() => void navigator.clipboard?.writeText(entry.path)}
                        >
                          <BrandIcon name="action/copy" size={13} />
                        </IconButton>
                        <IconButton
                          size="sm"
                          label={t("files.rename")}
                          onClick={() => {
                            setRenameTarget(entry);
                            setRenameDraft(entry.path);
                          }}
                        >
                          <BrandIcon name="action/pen" size={13} />
                        </IconButton>
                        <IconButton
                          size="sm"
                          label={t("common.delete")}
                          onClick={() => setDeleteTarget(entry)}
                        >
                          <BrandIcon name="action/delete" size={13} />
                        </IconButton>
                      </div>
                    </div>
                  </div>
                }
              >
                {!entry.isDirectory && (
                  <ContextMenuItem
                    icon={<BrandIcon name="action/eye" size={14} />}
                    label={t("preview.modePreview")}
                    onSelect={() => handleOpenEntry(entry)}
                  />
                )}
                <ContextMenuItem
                  icon={<IconMessageForward size={14} />}
                  label={t("files.insertPath")}
                  onSelect={() => handleInsertToChat(entry)}
                />
                <ContextMenuItem
                  icon={<BrandIcon name="action/copy" size={14} />}
                  label={t("files.copyPath")}
                  onSelect={() => void navigator.clipboard?.writeText(entry.path)}
                />
                {isElectron && !isRemoteTarget && displayRootPath && (
                  <ContextMenuItem
                    icon={<BrandIcon name="file/folder_open" size={14} />}
                    label={t("nav.revealFolder")}
                    onSelect={() => {
                      const abs = `${displayRootPath.replace(/\/+$/, "")}/${entry.path}`;
                      void revealInFileManager(abs);
                    }}
                  />
                )}
                <ContextMenuSeparator />
                <ContextMenuItem
                  icon={<BrandIcon name="action/pen" size={14} />}
                  label={t("files.rename")}
                  onSelect={() => {
                    setRenameTarget(entry);
                    setRenameDraft(entry.path);
                  }}
                />
                <ContextMenuItem
                  danger
                  icon={<BrandIcon name="action/delete" size={14} />}
                  label={t("common.delete")}
                  onSelect={() => setDeleteTarget(entry)}
                />
              </ContextMenu>
            ))}
          </div>
        )}
      </div>

      <Dialog
        open={newFileOpen}
        onOpenChange={(v) => {
          setNewFileOpen(v);
          if (!v) setModalError(null);
        }}
        title={t("files.newFile")}
        maxWidthClass="max-w-[380px]"
      >
        <form
          className="space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            const raw = newFileDraft.trim().replace(/^\/+/, "");
            if (!client || !targetWorkspaceId || !raw) return;
            const target = raw.includes("/") || !currentPath ? raw : `${currentPath}/${raw}`;
            const fileName = target.split("/").pop() || target;
            setModalError(null);
            void client
              .uploadBotFile(targetWorkspaceId, { path: target, dataBase64: "", overwrite: false })
              .then(() => {
                setNewFileDraft("");
                setNewFileOpen(false);
                void loadDir(currentPath);
                openFileInPreview({
                  source: "workspace",
                  botId: targetWorkspaceId,
                  path: target,
                  name: fileName,
                });
              })
              .catch((err) => setModalError(err instanceof Error ? err.message : "Failed"));
          }}
        >
          <Input
            autoFocus
            value={newFileDraft}
            onChange={(e) => setNewFileDraft(e.target.value)}
            placeholder={t("files.newFileName")}
          />
          {modalError && (
            <div className="text-[12px]" style={{ color: "var(--pi-danger)" }}>
              {modalError}
            </div>
          )}
          <div className="flex justify-end gap-2">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                setNewFileOpen(false);
                setModalError(null);
              }}
            >
              {t("common.cancel")}
            </Button>
            <Button type="submit" variant="primary" size="sm" disabled={!newFileDraft.trim()}>
              {t("common.confirm")}
            </Button>
          </div>
        </form>
      </Dialog>

      <Dialog
        open={mkdirOpen}
        onOpenChange={(v) => {
          setMkdirOpen(v);
          if (!v) setModalError(null);
        }}
        title={t("files.newFolder")}
        maxWidthClass="max-w-[380px]"
      >
        <form
          className="space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            const raw = mkdirDraft.trim().replace(/^\/+/, "");
            if (!client || !targetWorkspaceId || !raw) return;
            const target = raw.includes("/") || !currentPath ? raw : `${currentPath}/${raw}`;
            setModalError(null);
            void client
              .mkdirBotFile(targetWorkspaceId, target)
              .then(() => {
                setMkdirDraft("");
                setMkdirOpen(false);
                void loadDir(currentPath);
              })
              .catch((err) => setModalError(err instanceof Error ? err.message : "Failed"));
          }}
        >
          <Input
            autoFocus
            value={mkdirDraft}
            onChange={(e) => setMkdirDraft(e.target.value)}
            placeholder={t("files.newFolderName")}
          />
          {modalError && (
            <div className="text-[12px]" style={{ color: "var(--pi-danger)" }}>
              {modalError}
            </div>
          )}
          <div className="flex justify-end gap-2">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                setMkdirOpen(false);
                setModalError(null);
              }}
            >
              {t("common.cancel")}
            </Button>
            <Button type="submit" variant="primary" size="sm" disabled={!mkdirDraft.trim()}>
              {t("common.confirm")}
            </Button>
          </div>
        </form>
      </Dialog>

      <Dialog
        open={Boolean(renameTarget)}
        onOpenChange={(v) => {
          if (!v) {
            setRenameTarget(null);
            setModalError(null);
          }
        }}
        title={t("files.rename")}
        maxWidthClass="max-w-[400px]"
      >
        <form
          className="space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            if (!client || !targetWorkspaceId || !renameTarget || !renameDraft.trim()) return;
            setModalError(null);
            void client
              .renameBotFile(targetWorkspaceId, renameTarget.path, renameDraft.trim())
              .then(() => {
                setRenameTarget(null);
                void loadDir(currentPath);
              })
              .catch((err) => setModalError(err instanceof Error ? err.message : "Rename failed"));
          }}
        >
          <Input
            autoFocus
            value={renameDraft}
            onChange={(e) => setRenameDraft(e.target.value)}
            placeholder={t("files.renameTarget")}
          />
          {modalError && (
            <div className="text-[12px]" style={{ color: "var(--pi-danger)" }}>
              {modalError}
            </div>
          )}
          <div className="flex justify-end gap-2">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                setRenameTarget(null);
                setModalError(null);
              }}
            >
              {t("common.cancel")}
            </Button>
            <Button type="submit" variant="primary" size="sm" disabled={!renameDraft.trim()}>
              {t("common.save")}
            </Button>
          </div>
        </form>
      </Dialog>

      <ConfirmDialog
        open={overwriteQueue.length > 0}
        onOpenChange={(v) => {
          if (!v && overwriteQueue.length > 0) {
            const rest = overwriteQueue.slice(1);
            setOverwriteQueue([]);
            if (rest.length > 0) void uploadEntries(rest, false);
          }
        }}
        title={t("files.overwriteTitle")}
        description={t("files.overwriteConfirm", { name: overwriteQueue[0]?.name ?? "" })}
        confirmLabel={t("files.overwriteAction")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          const items = overwriteQueue;
          setOverwriteQueue([]);
          if (items.length > 0) {
            void uploadEntries(items, true);
          }
        }}
      />

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onOpenChange={(v) => {
          if (!v) setDeleteTarget(null);
        }}
        title={t("common.delete")}
        description={t("files.deleteConfirm", { name: deleteTarget?.name ?? "" })}
        confirmLabel={t("common.delete")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          if (!client || !targetWorkspaceId || !deleteTarget) return;
          void client
            .deleteBotFile(targetWorkspaceId, deleteTarget.path, deleteTarget.isDirectory)
            .then(() => loadDir(currentPath))
            .catch((err) => setError(err instanceof Error ? err.message : "Delete failed"));
        }}
      />
    </div>
  );
}
