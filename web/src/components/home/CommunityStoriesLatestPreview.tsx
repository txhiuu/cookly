"use client";

import { QueryClientContext } from "@tanstack/react-query";
import { ArrowRight, MessageSquare } from "lucide-react";
import Link from "next/link";
import { useContext } from "react";
import { useCommunityPostsQuery } from "@/features/community/use-community-query";

function CommunityStoriesLatestPreviewInner() {
  const postsQuery = useCommunityPostsQuery({
    page: 0,
    size: 2,
    sort: "createdAt,desc",
  });

  if (postsQuery.isLoading) {
    return (
      <div className="mt-4 space-y-2">
        <div className="h-12 animate-pulse rounded-[var(--radius-control)] bg-surface-tint" />
        <div className="h-12 animate-pulse rounded-[var(--radius-control)] bg-surface-tint" />
      </div>
    );
  }

  const items = postsQuery.data?.items ?? [];
  if (items.length === 0) {
    return (
      <p className="mt-4 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-xs text-text-muted">
        Chưa có bài chia sẻ thành phẩm công khai nào. Hãy là thành viên đầu tiên
        ghi lại món ngon của bạn!
      </p>
    );
  }

  return (
    <ul className="mt-4 space-y-2">
      {items.map((post) => (
        <li key={post.id}>
          <Link
            href={`/community/${encodeURIComponent(post.id)}`}
            className="flex items-center justify-between gap-3 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-sm transition-colors hover:border-sage"
          >
            <div className="min-w-0">
              <p className="truncate font-semibold text-text-primary">
                {post.title?.trim() || `Thành phẩm: ${post.recipeTitle}`}
              </p>
              <p className="truncate text-xs text-text-muted">
                {post.author?.fullName || "Thành viên Cookly"} · {post.recipeTitle}
              </p>
            </div>
            <span className="inline-flex shrink-0 items-center gap-1 text-xs text-sage-ink tabular-nums">
              <MessageSquare className="h-3.5 w-3.5" aria-hidden="true" />
              {post.commentCount}
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </span>
          </Link>
        </li>
      ))}
    </ul>
  );
}

export function CommunityStoriesLatestPreview() {
  const queryClient = useContext(QueryClientContext);
  if (!queryClient) {
    return null;
  }
  return <CommunityStoriesLatestPreviewInner />;
}
