import { IconCheck, IconLoader2 } from "@tabler/icons-react";
import type { AutoSaveStatus } from "../../hooks/useAutoSave";
import { useI18n } from "../../i18n";

export function AutoSaveBadge({
  status,
  error,
  onRetry,
}: {
  status: AutoSaveStatus;
  error?: string | null;
  onRetry?: () => void;
}) {
  const { t } = useI18n();

  if (status === "idle") return null;

  if (status === "saving") {
    return (
      <span
        className="inline-flex items-center gap-1 text-[11.5px] font-medium whitespace-nowrap"
        style={{ color: "var(--pi-ink-tertiary)" }}
      >
        <IconLoader2 size={12} stroke={2} className="animate-spin" />
        <span>{t("common.saving")}</span>
      </span>
    );
  }

  if (status === "saved") {
    return (
      <span
        className="inline-flex items-center gap-1 text-[11.5px] font-medium whitespace-nowrap"
        style={{ color: "var(--pi-success)" }}
      >
        <IconCheck size={12} stroke={2.2} />
        <span>{t("common.saved")}</span>
      </span>
    );
  }

  return (
    <span className="inline-flex items-center gap-1.5 text-[11.5px] font-medium">
      <span style={{ color: "var(--pi-danger)" }}>{error || t("conn.retry")}</span>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="underline underline-offset-2"
          style={{ color: "var(--pi-danger)" }}
        >
          {t("conn.retry")}
        </button>
      )}
    </span>
  );
}
