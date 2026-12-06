import { IconUsersGroup } from "@tabler/icons-react";
import type { HostBotDto, ProjectGroupDto } from "../../api/types";
import { BotAvatar } from "../shared/BrandAssets";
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
          color: "var(--pi-ink-tertiary)",
        }}
      >
        <IconUsersGroup size={Math.max(12, Math.round(size * 0.52))} stroke={1.7} />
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

  const cellSize = Math.max(8, Math.round(size * 0.42));
  const tile = (m: (typeof members)[number]) => (
    <BotAvatar
      key={m.ref}
      avatar={m.avatar}
      name={m.name}
      isHome={m.isHome}
      dark={dark}
      size={cellSize}
      rounded="rounded-[22%]"
    />
  );

  return (
    <span
      className="flex shrink-0 flex-col items-center justify-center gap-[1.5px] overflow-hidden rounded-[26%]"
      style={{
        width: size,
        height: size,
        background: "var(--pi-surface)",
        border: "0.5px solid var(--pi-hairline)",
      }}
    >
      <span className="flex items-center justify-center gap-[1.5px]">
        {tile(members[0])}
        {tile(members[1])}
      </span>
      {members.length >= 3 && (
        <span className="flex items-center justify-center gap-[1.5px]">
          {tile(members[2])}
          {members.length >= 4 && tile(members[3])}
        </span>
      )}
    </span>
  );
}
