import { useEffect, useRef, useState } from "react";
import { useAutoSave } from "../../hooks/useAutoSave";
import { useI18n } from "../../i18n";
import { resizeImageToDataUrl } from "../../lib/avatar";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, InfoTip, Input, NoticeBar, Textarea } from "../../ui";
import { AutoSaveBadge } from "../shared/AutoSaveBadge";
import { PiBrandMark } from "../shared/BrandAssets";

export function PersonalizationSettings() {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const dark = useSettingsStore((s) => s.dark);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const patchHostSettings = useSettingsStore((s) => s.patchHostSettings);

  const [nicknameDraft, setNicknameDraft] = useState(hostSettings?.userNickname ?? "");
  const [instructionDraft, setInstructionDraft] = useState(
    hostSettings?.customSystemInstruction ?? "",
  );
  const [savingAvatar, setSavingAvatar] = useState(false);
  const [avatarError, setAvatarError] = useState<string | null>(null);
  const avatarInputRef = useRef<HTMLInputElement | null>(null);
  const hydratedRef = useRef(false);
  const prevBaselinesRef = useRef({
    nickname: hostSettings?.userNickname ?? "",
    instruction: hostSettings?.customSystemInstruction ?? "",
  });

  useEffect(() => {
    if (!hostSettings) return;
    const nextNick = hostSettings.userNickname ?? "";
    const nextInst = hostSettings.customSystemInstruction ?? "";
    if (!hydratedRef.current) {
      hydratedRef.current = true;
      setNicknameDraft(nextNick);
      setInstructionDraft(nextInst);
    } else {
      if (
        nicknameDraft.trim() === prevBaselinesRef.current.nickname.trim() &&
        nextNick !== nicknameDraft
      ) {
        setNicknameDraft(nextNick);
      }
      if (
        instructionDraft.trim() === prevBaselinesRef.current.instruction.trim() &&
        nextInst !== instructionDraft
      ) {
        setInstructionDraft(nextInst);
      }
    }
    prevBaselinesRef.current = { nickname: nextNick, instruction: nextInst };
  }, [hostSettings, instructionDraft, nicknameDraft]);

  const nicknameBaseline = (hostSettings?.userNickname ?? "").trim();
  const instructionBaseline = (hostSettings?.customSystemInstruction ?? "").trim();

  const nicknameAutoSave = useAutoSave({
    value: nicknameDraft.trim(),
    serializedKey: nicknameDraft.trim(),
    baselineKey: nicknameBaseline,
    enabled: Boolean(client && hostSettings),
    debounceMs: 450,
    onSave: async (value) => {
      if (!client) return;
      const ok = await patchHostSettings(client, { userNickname: value });
      if (!ok) throw new Error(useSettingsStore.getState().settingsError || t("conn.retry"));
    },
  });

  const instructionAutoSave = useAutoSave({
    value: instructionDraft.trim(),
    serializedKey: instructionDraft.trim(),
    baselineKey: instructionBaseline,
    enabled: Boolean(client && hostSettings),
    debounceMs: 450,
    onSave: async (value) => {
      if (!client) return;
      const ok = await patchHostSettings(client, { customSystemInstruction: value });
      if (!ok) throw new Error(useSettingsStore.getState().settingsError || t("conn.retry"));
    },
  });

  if (!hostSettings) {
    return (
      <div className="py-10 text-center text-[13px]" style={{ color: "var(--pi-ink-tertiary)" }}>
        {t("common.loading")}
      </div>
    );
  }

  const avatarUrl = hostSettings.userAvatar?.trim() || "";
  const fallbackInitial = (hostSettings.userNickname || hostSettings.deviceName || "")
    .trim()
    .slice(0, 1)
    .toUpperCase();

  return (
    <div className="space-y-3">
      <div className="space-y-2 py-4">
        <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
          <div className="flex min-w-0 items-center gap-3.5">
            <div
              className="flex h-12 w-12 shrink-0 items-center justify-center overflow-hidden rounded-full"
              style={{
                background: "var(--pi-wash)",
                border: "0.5px solid var(--pi-hairline)",
                color: "var(--pi-ink-secondary)",
              }}
            >
              {avatarUrl ? (
                <img src={avatarUrl} alt="" className="h-full w-full object-cover" />
              ) : fallbackInitial ? (
                <span className="text-[16px] font-semibold">{fallbackInitial}</span>
              ) : (
                <PiBrandMark size={26} dark={dark} />
              )}
            </div>
            <div className="min-w-0">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.avatarLabel")}
              </div>
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-2">
            <input
              ref={avatarInputRef}
              type="file"
              accept="image/png,image/jpeg,image/webp"
              className="hidden"
              onChange={async (e) => {
                const file = e.target.files?.[0];
                e.target.value = "";
                if (!file || !client || savingAvatar) return;
                setAvatarError(null);
                setSavingAvatar(true);
                try {
                  const dataUrl = await resizeImageToDataUrl(file);
                  if (!dataUrl) {
                    setAvatarError(t("settings.avatarInvalid"));
                    return;
                  }
                  const ok = await patchHostSettings(client, { userAvatar: dataUrl });
                  if (!ok) {
                    setAvatarError(t("settings.avatarSaveFailed"));
                  }
                } finally {
                  setSavingAvatar(false);
                }
              }}
            />
            <Button
              variant="secondary"
              size="sm"
              disabled={!client || savingAvatar}
              onClick={() => avatarInputRef.current?.click()}
            >
              {avatarUrl ? t("settings.avatarChange") : t("settings.avatarUpload")}
            </Button>
            {avatarUrl && (
              <Button
                variant="ghost"
                size="sm"
                disabled={!client || savingAvatar}
                onClick={() => {
                  if (!client || savingAvatar) return;
                  setAvatarError(null);
                  setSavingAvatar(true);
                  void patchHostSettings(client, { clearUserAvatar: true })
                    .then((ok) => {
                      if (!ok) setAvatarError(t("settings.avatarSaveFailed"));
                    })
                    .finally(() => setSavingAvatar(false));
                }}
              >
                {t("settings.avatarRemove")}
              </Button>
            )}
          </div>
        </div>
        {avatarError && <NoticeBar tone="danger" message={avatarError} />}
      </div>

      <div className="flex flex-col justify-between gap-3 py-3.5 sm:flex-row sm:items-center">
        <div className="flex items-center gap-2">
          <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
            {t("settings.nicknameLabel")}
          </span>
          <AutoSaveBadge
            status={nicknameAutoSave.status}
            error={nicknameAutoSave.error}
            onRetry={() => void nicknameAutoSave.saveNow()}
          />
        </div>

        <div className="sm:w-[290px]">
          <Input
            value={nicknameDraft}
            maxLength={64}
            placeholder={t("settings.nicknamePlaceholder")}
            onChange={(e) => setNicknameDraft(e.target.value)}
            onBlur={() => void nicknameAutoSave.flush()}
          />
        </div>
      </div>

      <div className="space-y-3 py-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.customInstructionLabel")}
            </span>
            <InfoTip
              text={t("settings.customInstructionDesc")}
              label={t("settings.customInstructionLabel")}
            />
          </div>
          <AutoSaveBadge
            status={instructionAutoSave.status}
            error={instructionAutoSave.error}
            onRetry={() => void instructionAutoSave.saveNow()}
          />
        </div>

        <Textarea
          rows={5}
          value={instructionDraft}
          placeholder={t("settings.customInstructionPlaceholder")}
          onChange={(e) => setInstructionDraft(e.target.value)}
          onBlur={() => void instructionAutoSave.flush()}
        />
      </div>
    </div>
  );
}
