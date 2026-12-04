import type { HostBotDto, ProjectGroupDto } from "../../api/types";
import { BotAvatar, BrandIcon } from "../shared/BrandAssets";
import { botRefForHostBot } from "./mentionUtils";

export function GroupAvatar({
  group,
  bots,
  dark,
  size = 24,
}: {
  group: Pick<ProjectGroupDto, "name" | "memberBotRefs">;
  bots: HostBotDto[];
  dark: boolean;
  size?: number;
}) {
  const byRef = new Map<string, HostBotDto>();
  for (const bot of bots) {
    byRef.set(botRefForHostBot(bot), bot);
  }
  const members = group.memberBotRefs.slice(0, 4).map((ref) => {
    const found = byRef.get(ref);
    const fallbackName = ref.split(":").pop() || group.name;
    return {
      ref,
      name: found?.name ?? fallbackName,
      avatar: found?.avatar ?? null,
      isHome: found?.isHome ?? false,
    };
  });

  if (members.length === 0) {
    return (
      <span
        className="inline-flex shrink-0 items-center justify-center rounded-[26%]"
        style={{
          width: size,
          height: size,
          background: "var(--pi-surface)",
          border: "0.5px solid var(--pi-hairline)",
          color: "var(--pi-ink-secondary)",
        }}
      >
        <BrandIcon name="chat/new_chat" size={Math.round(size * 0.54)} />
      </span>
    );
  }

  if (members.length === 1) {
    return (
      <BotAvatar
        avatar={members[0].avatar}
        name={members[0].name}
        isHome={members[0].isHome}
        dark={dark}
        size={size}
        rounded="rounded-[26%]"
      />
    );
  }

  const cellSize = Math.max(8, Math.floor((size - 3) / 2));
  return (
    <span
      className="grid shrink-0 grid-cols-2 place-items-center gap-[1px] overflow-hidden rounded-[26%] p-[1px]"
      style={{
        width: size,
        height: size,
        background: "var(--pi-surface)",
        border: "0.5px solid var(--pi-hairline)",
      }}
    >
      {members.map((m) => (
        <BotAvatar
          key={m.ref}
          avatar={m.avatar}
          name={m.name}
          isHome={m.isHome}
          dark={dark}
          size={cellSize}
          rounded="rounded-[3px]"
        />
      ))}
    </span>
  );
}
