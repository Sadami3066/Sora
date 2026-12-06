export function isWorkbenchScopeRemote(
  scopeKey: string,
  bots: ReadonlyArray<{ id: string; deviceId?: string | null; isRemote?: boolean }>,
  groups: ReadonlyArray<{ id: string; workingDir?: { deviceId?: string | null } | null }>,
  fallbackLocalDeviceId?: string | null,
): boolean {
  if (!scopeKey || scopeKey === "super" || scopeKey === "home") return false;
  if (scopeKey.startsWith("remote:")) return true;
  if (scopeKey.startsWith("group:")) {
    const groupId = scopeKey.slice("group:".length);
    const group = groups.find((g) => g.id === groupId);
    const wdDev = group?.workingDir?.deviceId;
    if (!wdDev || wdDev === "local") return false;
    const localDeviceId = bots.find((b) => !b.isRemote)?.deviceId ?? fallbackLocalDeviceId;
    return Boolean(localDeviceId && wdDev !== localDeviceId);
  }
  return Boolean(bots.find((b) => b.id === scopeKey)?.isRemote);
}
