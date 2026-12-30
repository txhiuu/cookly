"use client";

import {
  createContext,
  useCallback,
  useContext,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { Badge, StatusBadge, type StatusKind } from "@/components/ui/badge";
import type {
  AdminModerationAction,
  AdminRecipeStatus,
} from "@/features/admin/types";
import type {
  RecipeDifficulty,
  RecipeSourceType,
} from "@/features/recipes/types";

const DATE_FORMATTER = new Intl.DateTimeFormat("vi-VN", {
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
});

const TIME_FORMATTER = new Intl.DateTimeFormat("vi-VN", {
  hour: "2-digit",
  minute: "2-digit",
});

export function formatAdminRecipeDateParts(
  iso: string | null | undefined,
): { date: string; time: string } {
  if (!iso) {
    return { date: "—", time: "" };
  }
  const parsed = new Date(iso);
  if (Number.isNaN(parsed.getTime())) {
    return { date: "—", time: "" };
  }
  return {
    date: DATE_FORMATTER.format(parsed),
    time: TIME_FORMATTER.format(parsed),
  };
}

export function formatAdminRecipeDateTime(
  iso: string | null | undefined,
): string {
  const { date, time } = formatAdminRecipeDateParts(iso);
  if (date === "—") {
    return "—";
  }
  return time ? `${date} • ${time}` : date;
}

const SOURCE_LABELS: Record<RecipeSourceType, string> = {
  MANUAL: "Thủ công",
  IMPORT: "Nhập file",
  USER_SUBMISSION: "Cộng đồng",
};

export function getRecipeSourceLabel(sourceType: RecipeSourceType): string {
  return SOURCE_LABELS[sourceType] ?? sourceType;
}

const DIFFICULTY_LABELS: Record<RecipeDifficulty, string> = {
  EASY: "Dễ",
  MEDIUM: "Trung bình",
  HARD: "Nâng cao",
};

export function getRecipeDifficultyLabel(difficulty: RecipeDifficulty): string {
  return DIFFICULTY_LABELS[difficulty] ?? difficulty;
}

const STATUS_LABELS: Record<AdminRecipeStatus, string> = {
  DRAFT: "Bản nháp",
  PENDING_REVIEW: "Chờ duyệt",
  PUBLISHED: "Đã xuất bản",
  REJECTED: "Từ chối",
  ARCHIVED: "Đã lưu trữ",
};

export function getRecipeStatusLabel(status: AdminRecipeStatus): string {
  return STATUS_LABELS[status] ?? status;
}

const MODERATION_ACTION_META: Record<
  AdminModerationAction,
  {
    label: string;
    variant: "sage" | "terracotta" | "danger" | "butter" | "neutral" | "outline";
  }
> = {
  SUBMIT_REVIEW: { label: "Gửi duyệt", variant: "butter" },
  PUBLISH: { label: "Xuất bản", variant: "sage" },
  REJECT: { label: "Từ chối", variant: "danger" },
  ARCHIVE: { label: "Lưu trữ", variant: "neutral" },
  UNARCHIVE: { label: "Bỏ lưu trữ", variant: "outline" },
  SOFT_DELETE: { label: "Xóa mềm", variant: "danger" },
  RESTORE: { label: "Khôi phục", variant: "sage" },
};

export function getModerationActionMeta(action: AdminModerationAction) {
  return MODERATION_ACTION_META[action] ?? { label: action, variant: "outline" as const };
}

export function AdminRecipeStatusBadges({
  status,
  deleted = false,
}: {
  status: AdminRecipeStatus;
  deleted?: boolean;
}) {
  return (
    <span className="inline-flex flex-wrap items-center gap-1.5">
      {deleted && (
        <Badge variant="danger">
          <span
            className="h-1.5 w-1.5 shrink-0 rounded-full bg-current opacity-80"
            aria-hidden="true"
          />
          <span>Đã xóa mềm</span>
        </Badge>
      )}
      <StatusBadge status={status as StatusKind} />
    </span>
  );
}

interface AdminAnnouncerContextValue {
  announcement: string;
  announce: (message: string) => void;
}

const AdminAnnouncerContext = createContext<AdminAnnouncerContextValue | null>(
  null,
);

function useLocalAnnouncerState(): AdminAnnouncerContextValue {
  const [announcement, setAnnouncement] = useState("");
  const counterRef = useRef(0);

  const announce = useCallback((message: string) => {
    const trimmed = message.trim();
    if (!trimmed) {
      return;
    }
    counterRef.current += 1;
    // Alternating trailing space ensures repeated identical announcements still trigger live-region updates cleanly.
    const suffix = counterRef.current % 2 === 0 ? " " : "";
    setAnnouncement(`${trimmed}${suffix}`);
  }, []);

  return { announcement, announce };
}

/**
 * Single persistent `#announce` live region hosted by `AdminShell` so Next.js route
 * caching never mounts duplicate `#announce` nodes across Admin views.
 */
export function AdminLiveAnnouncerProvider({
  children,
}: {
  children: ReactNode;
}) {
  const value = useLocalAnnouncerState();

  return (
    <AdminAnnouncerContext.Provider value={value}>
      <div
        id="announce"
        role="status"
        aria-live="polite"
        aria-atomic="true"
        className="sr-only"
      >
        {value.announcement}
      </div>
      {children}
    </AdminAnnouncerContext.Provider>
  );
}

/**
 * Connects to the persistent `AdminShell` `#announce` region when mounted inside `/admin`,
 * falling back to an isolated local live region when a view is tested standalone.
 */
export function useAccessibleAnnouncer() {
  const shared = useContext(AdminAnnouncerContext);
  const local = useLocalAnnouncerState();

  if (shared) {
    return {
      announcement: shared.announcement,
      announce: shared.announce,
      hasSharedLiveRegion: true,
    };
  }

  return {
    announcement: local.announcement,
    announce: local.announce,
    hasSharedLiveRegion: false,
  };
}
