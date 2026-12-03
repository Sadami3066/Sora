import { useEffect, useMemo, useState } from "react";
import { IconArrowLeft } from "@tabler/icons-react";
import { formatClockTime, mapHostMessageToTurn } from "../../api/mappers";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSessionStore } from "../../stores/sessionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, Card, Select } from "../../ui";
import { TurnItem } from "../chat/TurnItem";
import { BotAvatar, PiMascot } from "../shared/BrandAssets";

export function ArchivedSettings({
  onOpenBot,
}: {
  onOpenBot: (botId: string) => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const dark = useSettingsStore((s) => s.dark);
  const locale = useSettingsStore((s) => s.locale);
  const bots = useBotStore((s) => s.bots);
  const activeBotId = useSessionStore((s) => s.activeBotId);
  const archivesByBot = useSessionStore((s) => s.archivesByBot);
  const archivedDetail = useSessionStore((s) => s.archivedDetail);
  const loadBotArchives = useSessionStore((s) => s.loadBotArchives);
  const openArchive = useSessionStore((s) => s.openArchive);
  const closeArchive = useSessionStore((s) => s.closeArchive);

  const [selectedBotId, setSelectedBotId] = useState<string>(
    () => activeBotId || bots[0]?.id || "home",
  );

  useEffect(() => {
    if (!selectedBotId && bots[0]?.id) {
      setSelectedBotId(bots[0].id);
    }
  }, [bots, selectedBotId]);

  useEffect(() => {
    if (!client || !selectedBotId) return;
    void loadBotArchives(client, selectedBotId);
  }, [client, loadBotArchives, selectedBotId]);

  const botOptions = useMemo(
    () => bots.map((b) => ({ value: b.id, label: b.name })),
    [bots],
  );
  const archives = archivesByBot[selectedBotId] ?? [];
  const selectedBot = bots.find((b) => b.id === selectedBotId) ?? null;

  const detailTurns = useMemo(() => {
    if (!archivedDetail || archivedDetail.botId !== selectedBotId) return [];
    return archivedDetail.messages.map((m) => mapHostMessageToTurn(m, locale));
  }, [archivedDetail, locale, selectedBotId]);

  if (archivedDetail && archivedDetail.botId === selectedBotId) {
    return (
      <div className="space-y-4">
        <div className="flex items-center justify-between gap-2">
          <Button variant="secondary" size="sm" onClick={closeArchive}>
            <IconArrowLeft size={14} stroke={1.8} />
            <span>{t("common.back")}</span>
          </Button>
          {selectedBot && (
            <Button variant="ghost" size="sm" onClick={() => onOpenBot(selectedBot.id)}>
              {selectedBot.name}
            </Button>
          )}
        </div>
        <Card className="space-y-2 p-4">
          {detailTurns.map((turn) => (
            <TurnItem
              key={turn.id}
              turn={turn}
              sessionId={`archive:${archivedDetail.archiveId}`}
              isLastAssistant={false}
              compactProcess={false}
              dark={dark}
              canRetry={false}
              canRewind={false}
              onQuote={() => {}}
              onRetry={() => {}}
            />
          ))}
        </Card>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {botOptions.length > 0 && (
        <div className="flex items-center justify-between gap-3">
          {selectedBot ? (
            <button
              type="button"
              onClick={() => onOpenBot(selectedBot.id)}
              className="flex items-center gap-2 text-[13px] font-medium hover:underline"
              style={{ color: "var(--pi-ink)" }}
            >
              <BotAvatar
                avatar={selectedBot.avatar}
                name={selectedBot.name}
                isHome={selectedBot.isHome}
                isRemote={selectedBot.isRemote}
                dark={dark}
                size={20}
              />
              <span>{selectedBot.name}</span>
            </button>
          ) : (
            <div />
          )}
          <Select
            value={selectedBotId}
            onValueChange={(v) => {
              closeArchive();
              setSelectedBotId(v);
            }}
            options={botOptions}
            className="w-[220px]"
          />
        </div>
      )}

      {archives.length === 0 ? (
        <Card>
          <div className="flex flex-col items-center justify-center px-6 py-12 text-center">
            <PiMascot mood="waiting" size={52} dark={dark} className="mb-3" />
            <div className="text-[14px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("archived.empty")}
            </div>
          </div>
        </Card>
      ) : (
        <Card className="divide-y overflow-hidden p-1.5">
          {archives.map((item) => (
            <button
              key={item.archiveId}
              type="button"
              onClick={() => {
                if (client) void openArchive(client, selectedBotId, item.archiveId);
              }}
              className="flex w-full items-center justify-between gap-3 px-4 py-3 text-left transition-colors hover:bg-[var(--pi-hover)]"
              style={{ borderColor: "var(--pi-hairline)" }}
            >
              <div className="min-w-0 flex-1">
                <div className="truncate text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {item.preview || t("nav.untitledChat")}
                </div>
                <div className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {formatClockTime(item.archivedAt, locale)}
                </div>
              </div>
              <span
                className="shrink-0 text-[12px] tabular-nums"
                style={{ color: "var(--pi-ink-tertiary)" }}
              >
                {t("bot.archiveMessageCount", { count: item.messageCount })}
              </span>
            </button>
          ))}
        </Card>
      )}
    </div>
  );
}
